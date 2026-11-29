package pl.investassist.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@SuppressWarnings("unchecked")
class RefreshTokenServiceTest {

  private final Map<String, String> values = new HashMap<>();
  private final Set<String> activeHashes = new HashSet<>();
  private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
  private final RefreshTokenService service = new RefreshTokenService(redis, 60_000);
  private final UUID userId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    ValueOperations<String, String> valueOps = mock(ValueOperations.class);
    SetOperations<String, String> setOps = mock(SetOperations.class);
    when(redis.opsForValue()).thenReturn(valueOps);
    when(redis.opsForSet()).thenReturn(setOps);
    org.mockito.Mockito.doAnswer(inv -> values.put(inv.getArgument(0), inv.getArgument(1)))
        .when(valueOps).set(anyString(), anyString(), any(Duration.class));
    when(valueOps.get(any())).thenAnswer(inv -> values.get(inv.<String>getArgument(0)));
    when(valueOps.getAndDelete(anyString()))
        .thenAnswer(inv -> values.remove(inv.<String>getArgument(0)));
    when(setOps.add(anyString(), any(String[].class))).thenAnswer(inv -> {
      activeHashes.add(String.valueOf(inv.getRawArguments()[1] instanceof String[] items
          ? items[0] : inv.getArgument(1)));
      return 1L;
    });
    when(setOps.members(anyString())).thenAnswer(inv -> Set.copyOf(activeHashes));
    when(redis.delete(anyString()))
        .thenAnswer(inv -> values.remove(inv.<String>getArgument(0)) != null);
  }

  @Test
  void storesOnlyHashesAndConsumesTokenOnce() {
    String token = service.createRefreshToken(userId);

    assertThat(values.keySet()).noneMatch(key -> key.contains(token));
    assertThat(service.validateAndConsumeUserId(token)).contains(userId);
    assertThat(service.validateAndConsumeUserId(token)).isEmpty();
  }

  @Test
  void lateReuseRevokesEverySessionOfTheUser() {
    String stolen = service.createRefreshToken(userId);
    service.validateAndConsumeUserId(stolen);
    String rotated = service.createRefreshToken(userId);
    String usedKey = "refresh_used:" + TokenHashes.sha256(stolen);
    values.put(usedKey, userId + "|" + (System.currentTimeMillis() - 60_000));

    service.validateAndConsumeUserId(stolen);

    assertThat(service.validateAndConsumeUserId(rotated)).isEmpty();
    verify(redis).delete("refresh_user:" + userId);
  }

  @Test
  void acceptsSessionsStoredBeforeHashingButNotReplayedHashes() {
    String legacy = UUID.randomUUID().toString();
    values.put("refresh_token:" + legacy, userId.toString());
    String fresh = service.createRefreshToken(userId);

    assertThat(service.validateAndConsumeUserId(legacy)).contains(userId);
    assertThat(service.validateAndConsumeUserId(TokenHashes.sha256(fresh))).isEmpty();
  }
}
