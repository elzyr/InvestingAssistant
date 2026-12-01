package pl.investassist.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.Jwts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.common.enums.Currency;

class JwtServiceTest {

  private static final String SECRET = "unit-test-secret-that-is-long-enough-for-hs256";

  @Test
  void generateAccessToken_signsSubjectAndClaims() {
    JwtService service = new JwtService();
    ReflectionTestUtils.setField(service, "secretKey", SECRET);
    ReflectionTestUtils.setField(service, "jwtExpirationMs", 60_000L);
    service.init();
    User user = new User();
    user.setId(UUID.randomUUID());
    user.setEmail("user@example.com");
    user.setRole(Role.USER);
    user.setBaseCurrency(Currency.EUR);

    var claims = Jwts.parser()
        .verifyWith(JwtService.hmacKeyFromSecret(SECRET))
        .build()
        .parseSignedClaims(service.generateAccessToken(user))
        .getPayload();

    assertThat(claims.getSubject()).isEqualTo(user.getId().toString());
    assertThat(claims.get("baseCurrency", String.class)).isEqualTo("EUR");
  }

  @Test
  void hmacKeyFromSecret_rejectsShortSecret() {
    assertThatThrownBy(() -> JwtService.hmacKeyFromSecret("short"))
        .isInstanceOf(IllegalStateException.class);
  }
}
