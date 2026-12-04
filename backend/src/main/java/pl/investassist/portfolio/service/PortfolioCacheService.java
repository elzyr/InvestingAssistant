package pl.investassist.portfolio.service;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pl.investassist.config.CacheConfig;

@Service
public class PortfolioCacheService {

  private static final Logger log = LoggerFactory.getLogger(PortfolioCacheService.class);
  private static final String REDIS_VERSION_PREFIX = CacheConfig.KEY_PREFIX + "portfolioVersion::";
  private static final Duration VERSION_TTL = Duration.ofHours(24);
  private static final long REDIS_FALLBACK_BYPASS_NANOS = Duration.ofMinutes(10).toNanos();
  private static final int MAX_BYPASSED_PORTFOLIOS = 10_000;

  private final StringRedisTemplate stringRedisTemplate;
  private final ConcurrentHashMap<UUID, AtomicLong> inMemoryVersions = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<UUID, Long> bypassedUntilNanos = new ConcurrentHashMap<>();

  public PortfolioCacheService(@Autowired(required = false) StringRedisTemplate stringRedisTemplate) {
    this.stringRedisTemplate = stringRedisTemplate;
  }

  public boolean isCacheEnabled(UUID portfolioId) {
    if (portfolioId == null) {
      return false;
    }
    Long until = bypassedUntilNanos.get(portfolioId);
    if (until == null) {
      return true;
    }
    if (System.nanoTime() - until >= 0) {
      bypassedUntilNanos.remove(portfolioId, until);
      return true;
    }
    return false;
  }

  public String versionOf(UUID portfolioId) {
    if (portfolioId == null) {
      return "0";
    }
    if (stringRedisTemplate == null) {
      AtomicLong counter = inMemoryVersions.get(portfolioId);
      return counter != null ? Long.toString(counter.get()) : "0";
    }
    String key = REDIS_VERSION_PREFIX + portfolioId;
    try {
      String raw = stringRedisTemplate.opsForValue().get(key);
      return (raw != null && !raw.isBlank()) ? raw.trim() : "0";
    } catch (RuntimeException ex) {
      log.warn("Failed to read Redis portfolio cache version for portfolioId={}: {}", portfolioId, ex.getMessage());
      bypassPortfolio(portfolioId);
      return "0";
    }
  }

  public void evictPortfolioAfterCommit(UUID portfolioId) {
    if (portfolioId == null) {
      return;
    }
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          evictPortfolio(portfolioId);
        }
      });
      return;
    }
    evictPortfolio(portfolioId);
  }

  public void evictPortfolio(UUID portfolioId) {
    if (portfolioId == null) {
      return;
    }
    if (stringRedisTemplate == null) {
      inMemoryVersions.computeIfAbsent(portfolioId, ignored -> new AtomicLong()).incrementAndGet();
      return;
    }
    String key = REDIS_VERSION_PREFIX + portfolioId;
    try {
      Long next = stringRedisTemplate.opsForValue().increment(key);
      stringRedisTemplate.expire(key, VERSION_TTL);
      if (next != null) {
        bypassedUntilNanos.remove(portfolioId);
        return;
      }
      log.warn("Redis INCR returned null for key={}; bypassing cache for portfolioId={}", key, portfolioId);
    } catch (RuntimeException ex) {
      log.warn("Failed to increment Redis portfolio cache version for portfolioId={}: {}", portfolioId, ex.getMessage());
    }
    bypassPortfolio(portfolioId);
  }

  private void bypassPortfolio(UUID portfolioId) {
    if (bypassedUntilNanos.size() >= MAX_BYPASSED_PORTFOLIOS) {
      long now = System.nanoTime();
      bypassedUntilNanos.values().removeIf(until -> now - until >= 0);
      if (bypassedUntilNanos.size() >= MAX_BYPASSED_PORTFOLIOS) {
        bypassedUntilNanos.clear();
      }
    }
    bypassedUntilNanos.put(portfolioId, System.nanoTime() + REDIS_FALLBACK_BYPASS_NANOS);
  }
}
