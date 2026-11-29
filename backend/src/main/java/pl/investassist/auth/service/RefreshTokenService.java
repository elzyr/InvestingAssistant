package pl.investassist.auth.service;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class RefreshTokenService {

  private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

  private static final String REDIS_PREFIX = "refresh_token:";
  private static final String USED_PREFIX = "refresh_used:";
  private static final String USER_PREFIX = "refresh_user:";
  // Parallel tabs may send the same token almost at once
  private static final Duration REUSE_GRACE = Duration.ofSeconds(10);
  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

  private final StringRedisTemplate redisTemplate;
  private final long refreshExpirationMs;

  public RefreshTokenService(
      StringRedisTemplate redisTemplate,
      @Value("${jwt.refresh-expiration-ms:2592000000}") long refreshExpirationMs) {
    this.redisTemplate = redisTemplate;
    this.refreshExpirationMs = refreshExpirationMs;
  }

  public String createRefreshToken(UUID userId) {
    String token = UUID.randomUUID().toString();
    String hash = TokenHashes.sha256(token);
    Duration ttl = Duration.ofMillis(refreshExpirationMs);
    redisTemplate.opsForValue().set(REDIS_PREFIX + hash, userId.toString(), ttl);
    redisTemplate.opsForSet().add(USER_PREFIX + userId, hash);
    redisTemplate.expire(USER_PREFIX + userId, ttl);
    return token;
  }

  public Optional<UUID> validateAndConsumeUserId(String token) {
    String hash = TokenHashes.sha256(token);
    String userId = takeUserId(token, hash);
    if (userId == null) {
      revokeOnReuse(hash);
      return Optional.empty();
    }
    redisTemplate.opsForValue().set(
        USED_PREFIX + hash,
        userId + "|" + System.currentTimeMillis(),
        Duration.ofMillis(refreshExpirationMs));
    redisTemplate.opsForSet().remove(USER_PREFIX + userId, hash);
    return Optional.of(UUID.fromString(userId));
  }

  public void deleteRefreshToken(String token) {
    String hash = TokenHashes.sha256(token);
    String userId = takeUserId(token, hash);
    if (userId != null) {
      redisTemplate.opsForSet().remove(USER_PREFIX + userId, hash);
    }
  }

  private String takeUserId(String token, String hash) {
    String userId = redisTemplate.opsForValue().getAndDelete(REDIS_PREFIX + hash);
    // Sessions issued before hashing; the UUID check stops a leaked hash being replayed
    if (userId == null && UUID_PATTERN.matcher(token).matches()) {
      userId = redisTemplate.opsForValue().getAndDelete(REDIS_PREFIX + token);
    }
    return userId;
  }

  // A rotated token coming back later means it was copied: end all sessions of the user
  private void revokeOnReuse(String hash) {
    String used = redisTemplate.opsForValue().get(USED_PREFIX + hash);
    if (used == null) {
      return;
    }
    String[] parts = used.split("\\|");
    if (System.currentTimeMillis() - Long.parseLong(parts[1]) < REUSE_GRACE.toMillis()) {
      return;
    }
    String userKey = USER_PREFIX + parts[0];
    Set<String> hashes = redisTemplate.opsForSet().members(userKey);
    if (hashes != null) {
      hashes.forEach(active -> redisTemplate.delete(REDIS_PREFIX + active));
    }
    redisTemplate.delete(userKey);
    log.warn("Refresh token reuse detected, sessions revoked for user {}", parts[0]);
  }
}
