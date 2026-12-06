package pl.investassist.auth.service;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.auth.dto.AuthResponse;
import pl.investassist.auth.dto.RegisterRequest;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.InviteCodeRepository;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.RecordingTransactionManager;
import pl.investassist.common.enums.Currency;
import pl.investassist.social.service.FriendCodeGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

  @Test
  void register_translatesConcurrentDataIntegrityViolationToConflict() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    JwtService jwtService = mock(JwtService.class);
    RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            jwtService,
            refreshTokenService,
            mock(LoginAttemptService.class));

    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("INVITE-1")).thenReturn(true);
    when(userRepository.existsByEmail("dup@example.com")).thenReturn(false);
    when(passwordEncoder.encode("StrongPass123")).thenReturn("encoded");
    when(userRepository.saveAndFlush(any(User.class)))
        .thenThrow(new DataIntegrityViolationException("unique email violation"));

    RegisterRequest request =
        new RegisterRequest("DUP@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, "INVITE-1");

    assertThatThrownBy(() -> authService.register(request))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.CONFLICT));
  }

  @Test
  void register_rejectsInvalidOrAlreadyUsedInviteCode() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            mock(JwtService.class),
            mock(RefreshTokenService.class),
            mock(LoginAttemptService.class));

    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("BAD-CODE")).thenReturn(false);
    RegisterRequest request =
        new RegisterRequest("new@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, "BAD-CODE");

    assertThatThrownBy(() -> authService.register(request))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.FORBIDDEN));

    verify(passwordEncoder, never()).encode("StrongPass123");
    verify(userRepository, never()).saveAndFlush(any());
  }

  @Test
  void register_consumesOneTimeInviteCodeAtomically() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    JwtService jwtService = mock(JwtService.class);
    RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            jwtService,
            refreshTokenService,
            mock(LoginAttemptService.class));

    UUID userId = UUID.randomUUID();
    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("ONCE-123")).thenReturn(true);
    when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
    when(passwordEncoder.encode("StrongPass123")).thenReturn("encoded");
    when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
      User u = inv.getArgument(0);
      u.setId(userId);
      return u;
    });
    when(inviteCodeRepository.consumeCode(eq("ONCE-123"), eq(userId), any(LocalDateTime.class)))
        .thenReturn(0);

    RegisterRequest request =
        new RegisterRequest("new@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, " ONCE-123 ");

    assertThatThrownBy(() -> authService.register(request))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.FORBIDDEN));
  }

  @Test
  void login_validatesCredentialsAndIssuesTokens() {
    UserRepository userRepository = mock(UserRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    JwtService jwtService = mock(JwtService.class);
    RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    AuthService authService =
        new AuthService(
            userRepository,
            mock(InviteCodeRepository.class),
            passwordEncoder,
            jwtService,
            refreshTokenService,
            mock(LoginAttemptService.class));

    User user = new User("jan@example.com", "hashed", "Jan", "Kowalski", pl.investassist.auth.enums.Role.USER, Currency.PLN);
    java.util.UUID userId = java.util.UUID.randomUUID();
    user.setId(userId);

    when(userRepository.findByEmail("missing@example.com")).thenReturn(java.util.Optional.empty());
    assertThatThrownBy(() -> authService.login(new pl.investassist.auth.dto.LoginRequest("missing@example.com", "secret")))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED));

    when(userRepository.findByEmail("jan@example.com")).thenReturn(java.util.Optional.of(user));
    when(passwordEncoder.matches("wrongpass", "hashed")).thenReturn(false);
    assertThatThrownBy(() -> authService.login(new pl.investassist.auth.dto.LoginRequest("JAN@example.com", "wrongpass")))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED));

    when(passwordEncoder.matches("correctpass", "hashed")).thenReturn(true);
    when(jwtService.generateAccessToken(user)).thenReturn("access-jwt");
    when(jwtService.getJwtExpirationMs()).thenReturn(900_000L);
    when(refreshTokenService.createRefreshToken(userId)).thenReturn("refresh-token");

    var response = authService.login(new pl.investassist.auth.dto.LoginRequest(" jan@example.com ", "correctpass"));
    org.assertj.core.api.Assertions.assertThat(response.accessToken()).isEqualTo("access-jwt");
    org.assertj.core.api.Assertions.assertThat(response.refreshToken()).isEqualTo("refresh-token");
  }

  @Test
  void refreshToken_and_logout_handleInvalidAndBlankTokens() {
    UserRepository userRepository = mock(UserRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    JwtService jwtService = mock(JwtService.class);
    RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    AuthService authService =
        new AuthService(
            userRepository,
            mock(InviteCodeRepository.class),
            passwordEncoder,
            jwtService,
            refreshTokenService,
            mock(LoginAttemptService.class));

    when(refreshTokenService.validateAndConsumeUserId("expired")).thenReturn(java.util.Optional.empty());
    assertThatThrownBy(() -> authService.refreshToken(new pl.investassist.auth.dto.RefreshTokenRequest("expired")))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(((ResponseStatusException) ex).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED));

    authService.logout("   ");
    org.mockito.Mockito.verify(refreshTokenService, org.mockito.Mockito.never()).deleteRefreshToken(org.mockito.ArgumentMatchers.any());
    authService.logout("valid-token");
    org.mockito.Mockito.verify(refreshTokenService).deleteRefreshToken("valid-token");
  }

  @Test
  void login_blocksAccountAfterTooManyFailuresAndHashesForUnknownUsers() {
    UserRepository userRepository = mock(UserRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    LoginAttemptService attempts = mock(LoginAttemptService.class);
    when(passwordEncoder.encode(any())).thenReturn("dummy-hash");
    AuthService authService = new AuthService(
        userRepository,
        mock(InviteCodeRepository.class),
        passwordEncoder,
        mock(JwtService.class),
        mock(RefreshTokenService.class),
        attempts);
    var request = new pl.investassist.auth.dto.LoginRequest("ghost@example.com", "guess");

    assertThatThrownBy(() -> authService.login(request, "1.2.3.4")).isInstanceOf(ResponseStatusException.class);

    org.mockito.Mockito.verify(passwordEncoder).matches("guess", "dummy-hash");
    org.mockito.Mockito.verify(attempts).recordFailure("ghost@example.com", "1.2.3.4");

    when(attempts.isBlocked("ghost@example.com", "1.2.3.4")).thenReturn(true);
    assertThatThrownBy(() -> authService.login(request, "1.2.3.4"))
        .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(
            ((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
  }

  @Test
  void register_emailConstraintViolationDoesNotQueryFriendCodeOrRetryAndRollsBackRequiresNewTx() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    when(passwordEncoder.encode(any())).thenReturn("encoded");
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            mock(JwtService.class),
            mock(RefreshTokenService.class),
            mock(LoginAttemptService.class),
            new FriendCodeGenerator(),
            txManager);

    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("INV-1")).thenReturn(true);
    when(userRepository.existsByEmail("dup@example.com")).thenReturn(false);
    when(userRepository.existsByFriendCode(any())).thenReturn(false);
    when(userRepository.saveAndFlush(any(User.class)))
        .thenThrow(
            new DataIntegrityViolationException(
                "could not execute statement",
                new ConstraintViolationException(
                    "duplicate key",
                    new SQLException("ERROR: duplicate key value violates unique constraint \"uq_users_email\""),
                    "uq_users_email")));

    RegisterRequest request =
        new RegisterRequest("dup@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, "INV-1");

    assertThatThrownBy(() -> authService.register(request))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

    InOrder order = inOrder(userRepository);
    order.verify(userRepository).existsByEmail("dup@example.com");
    order.verify(userRepository).existsByFriendCode(any());
    order.verify(userRepository).saveAndFlush(any(User.class));
    order.verifyNoMoreInteractions();

    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"));
  }

  @Test
  void register_friendCodeCollisionRetriesInFreshRequiresNewTransactionWithFreshUserInstance() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    JwtService jwtService = mock(JwtService.class);
    RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    when(passwordEncoder.encode(any())).thenReturn("encoded");

    RecordingTransactionManager txManager = new RecordingTransactionManager();
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            jwtService,
            refreshTokenService,
            mock(LoginAttemptService.class),
            new FriendCodeGenerator(),
            txManager);

    UUID savedId = UUID.randomUUID();
    List<User> attemptedUsers = new ArrayList<>();
    List<Boolean> txActiveAtSave = new ArrayList<>();
    AtomicInteger attemptCounter = new AtomicInteger();

    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("INV-2")).thenReturn(true);
    when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
    when(userRepository.existsByFriendCode(any())).thenReturn(false);
    when(userRepository.saveAndFlush(any(User.class)))
        .thenAnswer(
            inv -> {
              User candidate = inv.getArgument(0);
              attemptedUsers.add(candidate);
              txActiveAtSave.add(TransactionSynchronizationManager.isActualTransactionActive());
              if (attemptCounter.getAndIncrement() == 0) {
                throw new DataIntegrityViolationException(
                    "could not execute statement",
                    new ConstraintViolationException(
                        "duplicate key",
                        new SQLException(
                            "ERROR: duplicate key value violates unique constraint \"uq_users_friend_code\""),
                        "uq_users_friend_code"));
              }
              candidate.setId(savedId);
              return candidate;
            });
    when(inviteCodeRepository.consumeCode(eq("INV-2"), eq(savedId), any(LocalDateTime.class)))
        .thenReturn(1);
    when(jwtService.generateAccessToken(any(User.class))).thenReturn("access-jwt");
    when(jwtService.getJwtExpirationMs()).thenReturn(900_000L);
    when(refreshTokenService.createRefreshToken(savedId)).thenReturn("refresh-jwt");

    RegisterRequest request =
        new RegisterRequest("new@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, "INV-2");

    AuthResponse response = authService.register(request);

    assertThat(response.accessToken()).isEqualTo("access-jwt");
    assertThat(attemptedUsers).hasSize(2);
    assertThat(attemptedUsers.get(0)).isNotSameAs(attemptedUsers.get(1));
    assertThat(txActiveAtSave).containsExactly(true, true);
    verify(inviteCodeRepository, times(1)).consumeCode(eq("INV-2"), eq(savedId), any(LocalDateTime.class));
    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "COMMIT"));
  }

  @Test
  void register_exhaustedFriendCodeCollisionsRollBackEachRequiresNewAttemptAndThrowConflict() {
    UserRepository userRepository = mock(UserRepository.class);
    InviteCodeRepository inviteCodeRepository = mock(InviteCodeRepository.class);
    PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    when(passwordEncoder.encode(any())).thenReturn("encoded");

    RecordingTransactionManager txManager = new RecordingTransactionManager();
    AuthService authService =
        new AuthService(
            userRepository,
            inviteCodeRepository,
            passwordEncoder,
            mock(JwtService.class),
            mock(RefreshTokenService.class),
            mock(LoginAttemptService.class),
            new FriendCodeGenerator(),
            txManager);

    List<User> attemptedUsers = new ArrayList<>();
    when(inviteCodeRepository.existsByCodeAndUsedAtIsNull("INV-3")).thenReturn(true);
    when(userRepository.existsByEmail("busy@example.com")).thenReturn(false);
    when(userRepository.existsByFriendCode(any())).thenReturn(false);
    when(userRepository.saveAndFlush(any(User.class)))
        .thenAnswer(
            inv -> {
              attemptedUsers.add(inv.getArgument(0));
              throw new DataIntegrityViolationException(
                  "duplicate key value violates unique constraint \"uq_users_friend_code\"");
            });

    RegisterRequest request =
        new RegisterRequest("busy@example.com", "StrongPass123", "Jan", "Test", Currency.PLN, "INV-3");

    assertThatThrownBy(() -> authService.register(request))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

    assertThat(attemptedUsers).hasSize(3);
    assertThat(attemptedUsers.get(0)).isNotSameAs(attemptedUsers.get(1));
    assertThat(attemptedUsers.get(1)).isNotSameAs(attemptedUsers.get(2));
    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"));
  }
}
