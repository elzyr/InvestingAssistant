package pl.investassist.expense.classifier;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.enums.ExpenseCategory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class MerchantNormalizer {

  // Everyday words that name a brand only when they lead the description
  private static final Set<String> AMBIGUOUS_PATTERNS = Set.of("temu", "dino", "warta", "bossa");

  private static final Pattern OPF_FULL_BLOCK = Pattern.compile(
      "/opf/[a-z0-9]+/[^/]+/[^/]+/\\d+/\\.?[a-z]{2}(?:/|\\b)",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern OPF_ACCOUNT_PART = Pattern.compile(
      "/opf/[a-z0-9]+/[^/\\s]+/?",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern OPF_TAIL_PART = Pattern.compile(
      "/\\d+/\\.?[a-z]{2}(?:/|\\b)",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern IBAN_OR_NRB_PATTERN = Pattern.compile(
      "\\bpl\\s*\\d{2}(?:[\\s-]?\\d{4}){6}\\b|"
          + "\\bpl\\d{26}\\b|"
          + "\\b[a-z]{2}\\d{2}(?:[\\s-]?\\d{4}){3,6}(?:[\\s-]?\\d{1,4})?\\b|"
          + "\\b\\d{2}(?:[\\s-]?\\d{4}){6}\\b|"
          + "\\b\\d{26}\\b",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern BLIK_PARTIES_PATTERN = Pattern.compile(
      "\\b(?:od|do)\\s*:\\s*[+\\d*x]+(?:[ -][+\\d*x]+)*",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern BANK_NOISE_PATTERN = Pattern.compile(
      "\\b(?:"
          + "zakup przy uzyciu karty(?:\\s*[-:/]+\\s*internet)?|"
          + "platnosc karta(?:\\s*[-:/]+\\s*internet)?|"
          + "transakcja karta(?:\\s*[-:/]+\\s*internet)?|"
          + "zakup karta(?:\\s*[-:/]+\\s*internet)?|"
          + "obciazenie karta(?:\\s*[-:/]+\\s*internet)?|"
          + "przelew na telefon(?:\\s+blik)?|"
          + "blik\\s+p2p(?:[\\s-]+(?:przychodzacy|wychodzacy))?|"
          + "przelew\\s+(?:zewnetrzny|wewnetrzny)(?:\\s+(?:przychodzacy|wychodzacy))?|"
          + "przelew\\s+(?:przychodzacy|wychodzacy)|"
          + "zlecenie stale|polecenie zaplaty|"
          + "card payment|pos purchase|contactless payment"
          + ")\\b",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern WL_PREFIX_PATTERN = Pattern.compile("\\bwl\\s*\\*\\s*", Pattern.CASE_INSENSITIVE);
  private static final Pattern GOOGLE_PREFIX_PATTERN = Pattern.compile("\\bgoogle\\s*\\*\\s*", Pattern.CASE_INSENSITIVE);
  private static final Pattern GOOGLE_DUP_PATTERN = Pattern.compile("\\bgoogle\\s+google\\b", Pattern.CASE_INSENSITIVE);

  private static final Pattern INLINE_METADATA_PATTERN = Pattern.compile(
      "(?:data transakcji\\s*:?\\s*\\d{2,4}[-./]\\d{2}[-./]\\d{2,4}|"
          + "nr karty\\s*:?\\s*[\\d*xX\\s-]+|"
          + "terminal\\s+\\w+|"
          + "\\b\\d{2}-\\d{3}\\b|"
          + "\\b(?:sp\\.?\\s*z\\s*o\\.?\\s*o\\.?|s\\.?\\s*a\\.?|sp\\.?\\s*k\\.?|sp\\.?\\s*j\\.?|ltd\\.?|gmbh|inc\\.?|llc|b\\.?v\\.?)\\b)",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern TRAILING_STORE_OR_CITY = Pattern.compile(
      "\\b(?:\\d{3,6}|warszawa|krakow|wroclaw|gdansk|poznan|lodz|katowice|szczecin|lublin|bydgoszcz|gdynia|bialystok|(?<!\\.)pl|pol)\\b",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern WHITESPACE_COLLAPSE = Pattern.compile("\\s+");
  private static final Pattern EDGE_SEPARATOR_PREFIX = Pattern.compile("^[:\\-/\\s]+");
  private static final Pattern EDGE_SEPARATOR_SUFFIX = Pattern.compile("[:\\-/\\s]+$");
  private static final Pattern SUBTEXT_EDGE_PREFIX = Pattern.compile("^[/\\-*|:;.,\\s]+");
  private static final Pattern SUBTEXT_EDGE_SUFFIX = Pattern.compile("[/\\-*|:;.,\\s]+$");
  private static final Pattern SUBTEXT_SEPARATORS = Pattern.compile("[/\\*|:;]+");
  private static final Pattern PHRASE_NON_ALNUM = Pattern.compile("[^a-z0-9\\s]");
  private static final Pattern LONG_DIGIT_TOKEN = Pattern.compile("\\b\\d{4,}\\b");
  private static final Pattern STRAY_DOT = Pattern.compile("(?<![a-z0-9])\\.|\\.(?![a-z0-9])");
  private static final Pattern CORE_NON_ALLOWED = Pattern.compile("[^a-z0-9\\s&.+]");
  private static final Pattern SLUG_NON_ALNUM = Pattern.compile("[^a-z0-9]+");
  private static final Pattern SLUG_EDGE_UNDERSCORES = Pattern.compile("^_+|_+$");
  private static final Pattern NON_ALPHA = Pattern.compile("[^a-z]+");

  private static final List<String> INVOICE_OR_TAX_CONTEXT = List.of(
      "faktura", "kwota netto", "wartosc netto", "wynagrodzenie", "brutto", "vat");

  private static final List<GatewayRule> GATEWAYS = List.of(
      new GatewayRule("przelewy24", "Przelewy24", Pattern.compile("\\b(?:przelewy24|p24|paypro)\\b")),
      new GatewayRule("payu", "PayU", Pattern.compile("\\bpayu\\b")),
      new GatewayRule("tpay", "Tpay", Pattern.compile("\\b(?:tpay|krajowy integrator platnosci)\\b")),
      new GatewayRule("autopay", "Autopay", Pattern.compile("\\b(?:autopay|blue media)\\b")),
      new GatewayRule("paypal", "PayPal", Pattern.compile("\\bpaypal\\b")),
      new GatewayRule("blik", "BLIK", Pattern.compile("\\b(?:transakcja blik|platnosc blik|blik)\\b")),
      new GatewayRule("apple", "Apple", Pattern.compile("\\bapple\\.com/bill\\b|\\bapple com bill\\b")),
      new GatewayRule("stripe", "Stripe", Pattern.compile("\\bstripe\\b|\\bsq\\s*\\*|\\bsumup\\s*\\*|\\bzettle\\b")),
      new GatewayRule("klarna", "Klarna", Pattern.compile("\\bklarna\\b")));

  private static final Set<String> GATEWAY_KEYS = Set.of(
      "payu", "przelewy24", "tpay", "autopay", "paypal", "blik", "apple", "stripe", "klarna");

  private static final String BRANDS_RESOURCE = "/expense/merchant-brands.json";

  private static final List<CanonicalBrand> CANONICAL_BRANDS =
      readBrands(MerchantNormalizer.class.getResourceAsStream(BRANDS_RESOURCE));

  private static final Map<String, ExpenseCategory> CATEGORY_BY_BRAND_KEY = CANONICAL_BRANDS.stream()
      .collect(Collectors.toUnmodifiableMap(CanonicalBrand::key, CanonicalBrand::category));

  public static boolean isGatewayKey(String key) {
    return key != null && GATEWAY_KEYS.contains(key.trim().toLowerCase(Locale.ROOT));
  }

  public NormalizedMerchant normalize(String rawDescription) {
    if (rawDescription == null || rawDescription.isBlank()) {
      return new NormalizedMerchant("unknown", "Unknown", null, false, "");
    }

    String ascii = ExpenseSupport.toAsciiLower(rawDescription);
    String stripped = stripNoise(ascii);

    GatewayRule detectedGateway = null;
    String subText = stripped;
    for (GatewayRule gateway : GATEWAYS) {
      Matcher matcher = gateway.pattern.matcher(stripped);
      if (matcher.find()) {
        detectedGateway = gateway;
        subText = matcher.replaceAll(" ");
        subText = cleanSubText(subText);
        break;
      }
    }

    String matchTarget = detectedGateway != null && !subText.isEmpty() ? subText : stripped;
    CanonicalBrand brand = findCanonicalBrand(matchTarget);
    if (brand == null && detectedGateway == null) {
      brand = findCanonicalBrand(ascii);
    }

    if (detectedGateway != null) {
      String phraseKey = derivePhraseKey(subText);
      if (brand != null) {
        return new NormalizedMerchant(
            brand.key,
            brand.display,
            phraseKey.isEmpty() ? brand.key : phraseKey,
            true,
            stripped);
      }
      String display = !phraseKey.isEmpty() ? toTitleCase(phraseKey) : detectedGateway.display;
      return new NormalizedMerchant(
          detectedGateway.key,
          display,
          phraseKey.isEmpty() ? null : phraseKey,
          true,
          stripped);
    }

    if (brand != null) {
      String phraseKey = derivePhraseKey(stripped);
      return new NormalizedMerchant(
          brand.key,
          brand.display,
          phraseKey.isEmpty() ? brand.key : phraseKey,
          false,
          stripped);
    }

    String cleanedCore = deriveMerchantCore(stripped);
    String merchantKey = toSlugKey(cleanedCore);
    if (merchantKey.isEmpty()) {
      merchantKey = "unknown";
    } else if (lookupBrandCategory(merchantKey) != null) {
      // An unmatched name must not inherit a brand category through its slug
      merchantKey += "_other";
    }
    String display = cleanedCore.isEmpty() ? "Unknown" : toTitleCase(cleanedCore);
    String phraseKey = derivePhraseKey(stripped);
    return new NormalizedMerchant(
        merchantKey,
        display,
        phraseKey.isEmpty() ? merchantKey : phraseKey,
        false,
        stripped);
  }

  public ExpenseCategory lookupBrandCategory(String merchantKey) {
    if (merchantKey == null || merchantKey.isBlank()) {
      return null;
    }
    return CATEGORY_BY_BRAND_KEY.get(merchantKey);
  }

  private static String stripNoise(String asciiLower) {
    String s = WHITESPACE_COLLAPSE.matcher(asciiLower).replaceAll(" ").trim();
    s = stripOpfBlock(s);
    s = IBAN_OR_NRB_PATTERN.matcher(s).replaceAll(" ");
    s = BLIK_PARTIES_PATTERN.matcher(s).replaceAll(" ");
    s = BANK_NOISE_PATTERN.matcher(s).replaceAll(" ");
    s = INLINE_METADATA_PATTERN.matcher(s).replaceAll(" ");
    s = WL_PREFIX_PATTERN.matcher(s).replaceAll(" ");
    s = GOOGLE_PREFIX_PATTERN.matcher(s).replaceAll("google ");
    s = GOOGLE_DUP_PATTERN.matcher(s).replaceAll("google");
    s = EDGE_SEPARATOR_PREFIX.matcher(s).replaceAll("");
    s = EDGE_SEPARATOR_SUFFIX.matcher(s).replaceAll("");
    return WHITESPACE_COLLAPSE.matcher(s).replaceAll(" ").trim();
  }

  private static String stripOpfBlock(String s) {
    Matcher full = OPF_FULL_BLOCK.matcher(s);
    if (full.find()) {
      String before = NON_ALPHA.matcher(s.substring(0, full.start())).replaceAll("");
      if (before.length() >= 2) {
        return full.replaceAll(" ");
      }
    }
    String out = OPF_ACCOUNT_PART.matcher(s).replaceAll(" ");
    return OPF_TAIL_PART.matcher(out).replaceAll(" ");
  }

  private static String cleanSubText(String raw) {
    String s = SUBTEXT_EDGE_PREFIX.matcher(raw).replaceAll("");
    s = SUBTEXT_EDGE_SUFFIX.matcher(s).replaceAll("");
    s = SUBTEXT_SEPARATORS.matcher(s).replaceAll(" ");
    return WHITESPACE_COLLAPSE.matcher(s).replaceAll(" ").trim();
  }

  private static String derivePhraseKey(String text) {
    if (text == null || text.isBlank()) {
      return "";
    }
    String cleaned = PHRASE_NON_ALNUM.matcher(text).replaceAll(" ");
    cleaned = LONG_DIGIT_TOKEN.matcher(cleaned).replaceAll(" ");
    cleaned = WHITESPACE_COLLAPSE.matcher(cleaned).replaceAll(" ").trim();
    if (cleaned.length() > 140) {
      cleaned = cleaned.substring(0, 140).trim();
    }
    return cleaned;
  }

  private static String deriveMerchantCore(String stripped) {
    String core = TRAILING_STORE_OR_CITY.matcher(stripped).replaceAll(" ");
    core = STRAY_DOT.matcher(core).replaceAll(" ");
    core = CORE_NON_ALLOWED.matcher(core).replaceAll(" ");
    core = WHITESPACE_COLLAPSE.matcher(core).replaceAll(" ").trim();
    if (core.isEmpty()) {
      core = PHRASE_NON_ALNUM.matcher(stripped).replaceAll(" ");
      core = WHITESPACE_COLLAPSE.matcher(core).replaceAll(" ").trim();
    }
    String[] tokens = WHITESPACE_COLLAPSE.split(core);
    int maxTokens = Math.min(tokens.length, 4);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < maxTokens; i++) {
      if (!tokens[i].isEmpty()) {
        if (!sb.isEmpty()) {
          sb.append(' ');
        }
        sb.append(tokens[i]);
      }
    }
    return sb.toString().trim();
  }

  private static String toSlugKey(String text) {
    String key = SLUG_NON_ALNUM.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("_");
    key = SLUG_EDGE_UNDERSCORES.matcher(key).replaceAll("");
    return key.length() > 120 ? key.substring(0, 120) : key;
  }

  private static String toTitleCase(String text) {
    String[] words = WHITESPACE_COLLAPSE.split(text);
    StringBuilder sb = new StringBuilder();
    for (String w : words) {
      if (w.isEmpty()) {
        continue;
      }
      if (!sb.isEmpty()) {
        sb.append(' ');
      }
      sb.append(Character.toUpperCase(w.charAt(0)));
      if (w.length() > 1) {
        sb.append(w.substring(1));
      }
    }
    String out = sb.toString();
    return out.length() > 120 ? out.substring(0, 120) : out;
  }

  private static CanonicalBrand findCanonicalBrand(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    for (CanonicalBrand brand : CANONICAL_BRANDS) {
      if (brand.key.equals("netto") && hasInvoiceOrTaxContext(text)) {
        continue;
      }
      for (String token : brand.patterns) {
        boolean matched = AMBIGUOUS_PATTERNS.contains(token)
            ? startsWithWord(text, token)
            : ExpenseSupport.containsWholePhrase(text, token);
        if (matched) {
          return brand;
        }
      }
    }
    return null;
  }

  private static boolean startsWithWord(String text, String word) {
    int start = 0;
    while (start < text.length() && !Character.isLetter(text.charAt(start))) {
      start++;
    }
    int end = start + word.length();
    return text.startsWith(word, start)
        && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)));
  }

  private static boolean hasInvoiceOrTaxContext(String text) {
    for (String ctx : INVOICE_OR_TAX_CONTEXT) {
      if (ExpenseSupport.containsWholePhrase(text, ctx)) {
        return true;
      }
    }
    return false;
  }

  static List<CanonicalBrand> readBrands(InputStream input) {
    if (input == null) {
      throw new IllegalStateException("Missing " + BRANDS_RESOURCE);
    }
    List<CanonicalBrand> brands;
    try (input) {
      brands = new ObjectMapper().readValue(input, new TypeReference<List<CanonicalBrand>>() {});
    } catch (IOException | JacksonException e) {
      throw new IllegalStateException("Cannot read " + BRANDS_RESOURCE, e);
    }
    if (brands == null || brands.isEmpty()) {
      throw new IllegalStateException("No brands in " + BRANDS_RESOURCE);
    }
    Set<String> keys = new HashSet<>();
    for (CanonicalBrand brand : brands) {
      if (brand == null || isBlank(brand.key) || isBlank(brand.display) || brand.category == null
          || brand.patterns == null || brand.patterns.isEmpty()
          || brand.patterns.stream().anyMatch(p -> isBlank(p) || !p.equals(ExpenseSupport.toAsciiLower(p)))) {
        throw new IllegalStateException("Invalid brand entry: " + brand);
      }
      if (!keys.add(brand.key)) {
        throw new IllegalStateException("Duplicate brand key: " + brand.key);
      }
    }
    return List.copyOf(brands);
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private record GatewayRule(String key, String display, Pattern pattern) {}

  record CanonicalBrand(
      String key, String display, ExpenseCategory category, List<String> patterns) {}
}
