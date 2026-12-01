package pl.investassist.auth.service;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

// Per-account limit; the proxy limit per IP does not stop distributed guessing
@Service
public class LoginAttemptService {

  static final int MAX_FAILURES = 10;
  static final Duration WINDOW = Duration.ofMinutes(15);
  private static final String PREFIX = "login_failures:";
  private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);
  private static final RedisScript<Long> INCREMENT_WITH_TTL_SCRIPT = RedisScript.of(
      "local v = redis.call('INCR', KEYS[1])\n"
          + "if v == 1 or redis.call('TTL', KEYS[1]) < 0 then\n"
          + "  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))\n"
          + "end\n"
          + "return v",
      Long.class);

  private final StringRedisTemplate redisTemplate;

  public LoginAttemptService(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  public boolean isBlocked(String email) {
    try {
      String failures = redisTemplate.opsForValue().get(key(email));
      return failures != null && Integer.parseInt(failures) >= MAX_FAILURES;
    } catch (RuntimeException e) {
      log.warn("Login attempt check failed: {}", e.getMessage());
      return false;
    }
  }

  public void recordFailure(String email) {
    try {
      redisTemplate.execute(
          INCREMENT_WITH_TTL_SCRIPT, List.of(key(email)), Long.toString(WINDOW.toSeconds()));
    } catch (RuntimeException e) {
      log.warn("Recording a failed login attempt failed: {}", e.getMessage());
    }
  }

  public void reset(String email) {
    try {
      redisTemplate.delete(key(email));
    } catch (RuntimeException e) {
      log.warn("Resetting login attempts failed: {}", e.getMessage());
    }
  }

  private static String key(String email) {
    return PREFIX + TokenHashes.sha256(email);
  }
}
