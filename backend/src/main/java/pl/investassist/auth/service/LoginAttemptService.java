package pl.investassist.auth.service;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

// Per-account limit; the proxy limit per IP does not stop distributed guessing
@Service
public class LoginAttemptService {

  static final int MAX_FAILURES = 10;
  static final Duration WINDOW = Duration.ofMinutes(15);
  private static final String PREFIX = "login_failures:";

  private final StringRedisTemplate redisTemplate;

  public LoginAttemptService(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  public boolean isBlocked(String email) {
    String failures = redisTemplate.opsForValue().get(key(email));
    return failures != null && Integer.parseInt(failures) >= MAX_FAILURES;
  }

  public void recordFailure(String email) {
    String key = key(email);
    Long failures = redisTemplate.opsForValue().increment(key);
    if (failures != null && failures == 1) {
      redisTemplate.expire(key, WINDOW);
    }
  }

  public void reset(String email) {
    redisTemplate.delete(key(email));
  }

  private static String key(String email) {
    return PREFIX + TokenHashes.sha256(email);
  }
}
