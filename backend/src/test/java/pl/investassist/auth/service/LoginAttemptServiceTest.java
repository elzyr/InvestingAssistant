package pl.investassist.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class LoginAttemptServiceTest {

  private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
  private final LoginAttemptService service = new LoginAttemptService(redis);

  @Test
  @SuppressWarnings("unchecked")
  void recordFailure_incrementsAndSetsTtlInOneScript() {
    service.recordFailure("user@example.com", "203.0.113.10");

    ArgumentCaptor<RedisScript<Long>> script = ArgumentCaptor.forClass(RedisScript.class);
    verify(redis, org.mockito.Mockito.times(2))
        .execute(script.capture(), anyList(), eq("900"));
    assertThat(script.getValue().getScriptAsString()).contains("INCR", "TTL", "EXPIRE");
  }

  @Test
  @SuppressWarnings("unchecked")
  void redisOutageDoesNotBreakLogin() {
    RuntimeException down = new IllegalStateException("down");
    when(redis.opsForValue()).thenThrow(down);
    when(redis.execute(any(RedisScript.class), anyList(), any())).thenThrow(down);
    when(redis.delete(anyString())).thenThrow(down);

    assertThat(service.isBlocked("user@example.com", "203.0.113.10")).isFalse();
    assertThatCode(() -> service.recordFailure("user@example.com", "203.0.113.10"))
        .doesNotThrowAnyException();
    assertThatCode(() -> service.reset("user@example.com")).doesNotThrowAnyException();
  }
}
