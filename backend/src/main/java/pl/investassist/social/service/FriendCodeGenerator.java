package pl.investassist.social.service;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

@Component
public class FriendCodeGenerator {

  private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final int CODE_LENGTH = 8;
  private static final int MAX_ATTEMPTS = 32;

  private final SecureRandom random = new SecureRandom();

  public String generate() {
    StringBuilder sb = new StringBuilder(CODE_LENGTH);
    for (int i = 0; i < CODE_LENGTH; i++) {
      sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    }
    return sb.toString();
  }

  public String generateUnique(Predicate<String> existsCheck) {
    for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
      String candidate = generate();
      if (!existsCheck.test(candidate)) {
        return candidate;
      }
    }
    throw new IllegalStateException("Unable to generate unique friend code");
  }

  public static String normalize(String rawCode) {
    return rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
  }
}
