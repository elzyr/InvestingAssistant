package pl.investassist.auth.service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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

@Service
public class AuthService {

  private final UserRepository userRepository;
  private final InviteCodeRepository inviteCodeRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtService jwtService;
  private final RefreshTokenService refreshTokenService;

  private final LoginAttemptService loginAttempts;
  private final String unknownUserHash;

  public AuthService(
      UserRepository userRepository,
      InviteCodeRepository inviteCodeRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService,
      RefreshTokenService refreshTokenService,
      LoginAttemptService loginAttempts) {
    this.loginAttempts = loginAttempts;
    this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    this.userRepository = userRepository;
    this.inviteCodeRepository = inviteCodeRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtService = jwtService;
    this.refreshTokenService = refreshTokenService;
  }

  @Transactional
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

    User user =
        new User(
            normalizedEmail,
            hashedPassword,
            request.firstName().trim(),
            request.lastName().trim(),
            Role.USER,
            currency);

    User savedUser;
    try {
      savedUser = userRepository.saveAndFlush(user);
    } catch (DataIntegrityViolationException ex) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "User with email " + normalizedEmail + " already exists");
    }

    if (inviteCodeRepository.consumeCode(inviteCode, savedUser.getId(), LocalDateTime.now()) == 0) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "error.invalid_invite_code");
    }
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
