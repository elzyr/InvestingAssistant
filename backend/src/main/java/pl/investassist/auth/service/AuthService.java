package pl.investassist.auth.service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.auth.dto.AuthResponse;
import pl.investassist.auth.dto.LoginRequest;
import pl.investassist.auth.dto.RefreshTokenRequest;
import pl.investassist.auth.dto.RegisterRequest;
import pl.investassist.auth.dto.UserProfileResponse;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.auth.repository.InviteCodeRepository;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.social.service.FriendCodeGenerator;

@Service
public class AuthService {

  private static final int FRIEND_CODE_SAVE_RETRIES = 3;

  private final UserRepository userRepository;
  private final InviteCodeRepository inviteCodeRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtService jwtService;
  private final RefreshTokenService refreshTokenService;

  private final LoginAttemptService loginAttempts;
  private final FriendCodeGenerator friendCodeGenerator;
  private final TransactionTemplate requiresNewTxTemplate;
  private final String unknownUserHash;

  @Autowired
  public AuthService(
      UserRepository userRepository,
      InviteCodeRepository inviteCodeRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      RefreshTokenService refreshTokenService,
      LoginAttemptService loginAttempts,
      FriendCodeGenerator friendCodeGenerator,
      PlatformTransactionManager transactionManager) {
    this.loginAttempts = loginAttempts;
    this.friendCodeGenerator = friendCodeGenerator;
    this.requiresNewTxTemplate = createRequiresNewTemplate(transactionManager);
    this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    this.userRepository = userRepository;
    this.inviteCodeRepository = inviteCodeRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtService = jwtService;
    this.refreshTokenService = refreshTokenService;
  }

  public AuthService(
      UserRepository userRepository,
      InviteCodeRepository inviteCodeRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      RefreshTokenService refreshTokenService,
      LoginAttemptService loginAttempts,
      FriendCodeGenerator friendCodeGenerator) {
    this(
        userRepository,
        inviteCodeRepository,
        passwordEncoder,
        jwtService,
        refreshTokenService,
        loginAttempts,
        friendCodeGenerator,
        null);
  }

  public AuthService(
      UserRepository userRepository,
      InviteCodeRepository inviteCodeRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      RefreshTokenService refreshTokenService,
      LoginAttemptService loginAttempts) {
    this(
        userRepository,
        inviteCodeRepository,
        passwordEncoder,
        jwtService,
        refreshTokenService,
        loginAttempts,
        new FriendCodeGenerator(),
        null);
  }

  public AuthResponse register(RegisterRequest request) {
    String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
    String inviteCode = request.inviteCode().trim();
    if (!inviteCodeRepository.existsByCodeAndUsedAtIsNull(inviteCode)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "error.invalid_invite_code");
    }
    if (userRepository.existsByEmail(normalizedEmail)) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "User with email " + normalizedEmail + " already exists");
    }

    Currency currency = request.baseCurrency() != null ? request.baseCurrency() : Currency.PLN;
    String hashedPassword = passwordEncoder.encode(request.password());
    String firstName = request.firstName().trim();
    String lastName = request.lastName().trim();

    User savedUser =
        saveWithUniqueFriendCode(
            normalizedEmail, hashedPassword, firstName, lastName, currency, inviteCode);

    return issueTokens(savedUser);
  }

  public AuthResponse login(LoginRequest request) {
    return login(request, null);
  }

  public AuthResponse login(LoginRequest request, String clientIp) {
    String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
    if (loginAttempts.isBlocked(normalizedEmail, clientIp)) {
      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS, "error.too_many_login_attempts");
    }
    User user = userRepository.findByEmail(normalizedEmail).orElse(null);
    // Unknown accounts pay the same hashing cost, so timing does not reveal them
    boolean matches = passwordEncoder.matches(
        request.password(), user != null ? user.getPasswordHash() : unknownUserHash);

    if (user == null || !matches) {
      loginAttempts.recordFailure(normalizedEmail, clientIp);
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }

    loginAttempts.reset(normalizedEmail);
    return issueTokens(user);
  }

  public AuthResponse refreshToken(RefreshTokenRequest request) {
    UUID userId =
        refreshTokenService
            .validateAndConsumeUserId(request.refreshToken())
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token"));

    User user =
        userRepository
            .findById(userId)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "User associated with token not found"));

    return issueTokens(user);
  }

  public void logout(String refreshToken) {
    if (refreshToken != null && !refreshToken.isBlank()) {
      refreshTokenService.deleteRefreshToken(refreshToken);
    }
  }

  private User saveWithUniqueFriendCode(
      String normalizedEmail,
      String hashedPassword,
      String firstName,
      String lastName,
      Currency currency,
      String inviteCode) {
    for (int attempt = 0; attempt < FRIEND_CODE_SAVE_RETRIES; attempt++) {
      try {
        return executeInNewTransaction(
            () -> {
              User candidate =
                  new User(
                      normalizedEmail, hashedPassword, firstName, lastName, Role.USER, currency);
              candidate.setFriendCode(
                  friendCodeGenerator.generateUnique(userRepository::existsByFriendCode));
              User saved = userRepository.saveAndFlush(candidate);
              if (inviteCodeRepository.consumeCode(
                      inviteCode, saved.getId(), LocalDateTime.now())
                  == 0) {
                throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "error.invalid_invite_code");
              }
              return saved;
            });
      } catch (DataIntegrityViolationException ex) {
        if (!isFriendCodeConstraintViolation(ex) || attempt == FRIEND_CODE_SAVE_RETRIES - 1) {
          throw new ResponseStatusException(
              HttpStatus.CONFLICT, "User with email " + normalizedEmail + " already exists");
        }
      }
    }
    throw new ResponseStatusException(
        HttpStatus.CONFLICT, "User with email " + normalizedEmail + " already exists");
  }

  private <T> T executeInNewTransaction(Supplier<T> action) {
    if (requiresNewTxTemplate == null) {
      return action.get();
    }
    return requiresNewTxTemplate.execute(status -> action.get());
  }

  private static TransactionTemplate createRequiresNewTemplate(
      PlatformTransactionManager transactionManager) {
    if (transactionManager == null) {
      return null;
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template;
  }

  private static boolean isFriendCodeConstraintViolation(Throwable ex) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    Throwable current = ex;
    while (current != null && visited.add(current)) {
      if (current instanceof ConstraintViolationException cve) {
        String constraint = cve.getConstraintName();
        if (constraint != null && constraint.toLowerCase(Locale.ROOT).contains("friend_code")) {
          return true;
        }
      }
      String msg = current.getMessage();
      if (msg != null && msg.toLowerCase(Locale.ROOT).contains("friend_code")) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private AuthResponse issueTokens(User user) {
    String accessToken = jwtService.generateAccessToken(user);
    String refreshToken = refreshTokenService.createRefreshToken(user.getId());
    return AuthResponse.of(
        accessToken,
        refreshToken,
        jwtService.getJwtExpirationMs(),
        UserProfileResponse.from(user));
  }
}
