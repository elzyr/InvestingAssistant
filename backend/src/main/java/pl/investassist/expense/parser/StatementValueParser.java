package pl.investassist.expense.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.investassist.expense.ExpenseSupport;

final class StatementValueParser {

  static final String CURRENCY_CODES =
      "PLN|EUR|USD|GBP|CHF|CZK|NOK|SEK|DKK|JPY|CAD|AUD|HUF";
  private static final Pattern CURRENCY_CODE_PATTERN =
      Pattern.compile("\\b(" + CURRENCY_CODES + ")\\b");
  static final Pattern LEADING_DATE_PATTERN = Pattern.compile(
      "^\\s*(\\d{4}-\\d{2}-\\d{2}|\\d{2}[./-]\\d{2}[./-]\\d{4}|\\d{1,2}\\s+[A-Za-zĄĆĘŁŃÓŚŹŻąćęłńóśźż]{3,4}\\s+\\d{4})\\b");
  static final Pattern PDF_MONEY_TOKEN_PATTERN = Pattern.compile(
      "(?<![\\d.,])([+\\-\\u2212\\u2013\\u2014]?\\s*(?:[$€£]\\s*)?(?:\\d{1,3}(?:[ \\u00A0\\u202F.]\\d{3}){1,6}+,\\d{2}|\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3}){1,6}+\\.\\d{2}|\\d{1,3}(?:,\\d{3}){1,6}+\\.\\d{2}|\\d+[.,]\\d{2}))(?:\\s*(" + CURRENCY_CODES + "|zł|zl|[$€£]))?(?=$|\\s|;)",
      Pattern.CASE_INSENSITIVE);
  static final List<String> SUMMARY_LABELS = List.of(
      "saldo poczatkowe", "saldo koncowe", "saldo otwarcia", "saldo zamkniecia",
      "opening balance", "closing balance", "suma obrotow", "suma obciazen", "suma uznan",
      "podsumowanie", "liczba operacji");
  private static final int MAX_AMOUNT_LENGTH = 64;
  private static final Map<String, Integer> MONTH_MAP = buildMonthMap();
  private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;
  private static final DateTimeFormatter DOT_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DateTimeFormatter DASH_DMY = DateTimeFormatter.ofPattern("dd-MM-yyyy");
  private static final DateTimeFormatter SLASH_DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  private StatementValueParser() {}

  static BigDecimal parseAmount(String raw) {
    if (raw == null) {
      return null;
    }
    String s = raw.trim();
    if (s.isEmpty() || s.length() > MAX_AMOUNT_LENGTH) {
      return null;
    }
    s = s.replace('\u00A0', ' ')
        .replace('\u202F', ' ')
        .replace('\u2212', '-')
        .replace('–', '-')
        .replace('—', '-');

    boolean negative = false;
    if (s.startsWith("(") && s.endsWith(")")) {
      negative = true;
      s = s.substring(1, s.length() - 1).trim();
    }

    s = s.replaceAll("(?iu)(?<!\\p{L})(PLN|EUR|USD|GBP|CHF|CZK|NOK|SEK|DKK|JPY|CAD|AUD|HUF|zł|zl)(?!\\p{L})", "")
        .replace("$", "")
        .replace("€", "")
        .replace("£", "")
        .trim();

    if (s.startsWith("-")) {
      negative = true;
      s = s.substring(1).trim();
    } else if (s.startsWith("+")) {
      s = s.substring(1).trim();
    }

    s = s.replace(" ", "");
    if (s.isEmpty() || !s.matches("\\d+(?:[.,]\\d+)*")) {
      return null;
    }

    int lastComma = s.lastIndexOf(',');
    int lastDot = s.lastIndexOf('.');
    String normalized;
    if (lastComma >= 0 && lastDot >= 0) {
      if (lastComma > lastDot) {
        if (!s.matches("\\d{1,3}(?:\\.\\d{3})+,\\d{1,2}")) {
          return null;
        }
        normalized = s.replace(".", "").replace(",", ".");
      } else {
        if (!s.matches("\\d{1,3}(?:,\\d{3})+\\.\\d{1,2}")) {
          return null;
        }
        normalized = s.replace(",", "");
      }
    } else if (lastComma >= 0) {
      int digitsAfter = s.length() - lastComma - 1;
      int commaCount = (int) s.chars().filter(c -> c == ',').count();
      if (commaCount == 1 && (digitsAfter != 3 || s.startsWith("0,"))) {
        normalized = s.replace(",", ".");
      } else if (s.matches("[1-9]\\d{0,2}(?:,\\d{3})+")) {
        normalized = s.replace(",", "");
      } else {
        return null;
      }
    } else if (lastDot >= 0) {
      int digitsAfter = s.length() - lastDot - 1;
      int dotCount = (int) s.chars().filter(c -> c == '.').count();
      if (dotCount == 1 && (digitsAfter != 3 || s.startsWith("0."))) {
        normalized = s;
      } else if (s.matches("[1-9]\\d{0,2}(?:\\.\\d{3})+")) {
        normalized = s.replace(".", "");
      } else {
        return null;
      }
    } else {
      normalized = s;
    }

    try {
      BigDecimal val = new BigDecimal(normalized);
      if (negative && val.compareTo(BigDecimal.ZERO) > 0) {
        val = val.negate();
      }
      return ExpenseSupport.scale2(val);
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  static LocalDate parseDate(String raw) {
    if (raw == null) {
      return null;
    }
    String s = raw.trim();
    if (s.isEmpty()) {
      return null;
    }
    if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') {
      try {
        return LocalDate.parse(s.substring(0, 10), ISO_DATE);
      } catch (DateTimeParseException ignored) {
      }
    }
    if (s.length() >= 10 && s.charAt(2) == '.' && s.charAt(5) == '.') {
      try {
        return LocalDate.parse(s.substring(0, 10), DOT_DATE);
      } catch (DateTimeParseException ignored) {
      }
    }
    if (s.length() >= 10 && s.charAt(2) == '-' && s.charAt(5) == '-') {
      try {
        return LocalDate.parse(s.substring(0, 10), DASH_DMY);
      } catch (DateTimeParseException ignored) {
      }
    }
    if (s.length() >= 10 && s.charAt(2) == '/' && s.charAt(5) == '/') {
      try {
        return LocalDate.parse(s.substring(0, 10), SLASH_DMY);
      } catch (DateTimeParseException ignored) {
      }
    }
    String[] parts = s.split("\\s+");
    if (parts.length >= 3) {
      try {
        int day = Integer.parseInt(parts[0]);
        Integer month = MONTH_MAP.get(ExpenseSupport.toAsciiLower(parts[1]).replace(".", ""));
        int year = Integer.parseInt(parts[2].substring(0, 4));
        if (month != null && day >= 1 && day <= 31 && year >= 1990 && year <= 2100) {
          return LocalDate.of(year, month, day);
        }
      } catch (Exception ignored) {
      }
    }
    return null;
  }

  static boolean containsSummaryLabel(String line) {
    String norm = ExpenseSupport.toAsciiLower(line);
    return SUMMARY_LABELS.stream().anyMatch(norm::contains);
  }

  static String extractCurrencyFromText(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    Matcher m = CURRENCY_CODE_PATTERN.matcher(text.toUpperCase(Locale.ROOT));
    if (m.find()) {
      return m.group(1);
    }
    if (text.contains("€")) {
      return "EUR";
    }
    if (text.contains("$")) {
      return "USD";
    }
    if (text.contains("£")) {
      return "GBP";
    }
    if (text.toLowerCase(Locale.ROOT).contains("zł")) {
      return "PLN";
    }
    return null;
  }

  static String normalizeCurrencyToken(String raw, String fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    String trimmed = raw.trim();
    return switch (trimmed.toLowerCase(Locale.ROOT)) {
      case "$", "usd" -> "USD";
      case "€", "eur" -> "EUR";
      case "£", "gbp" -> "GBP";
      case "zł", "zl", "pln" -> "PLN";
      default -> {
        String clean = trimmed.replaceAll("[^A-Za-z]", "").toUpperCase(Locale.ROOT);
        yield clean.length() == 3 ? clean : fallback;
      }
    };
  }

  static ParsedTransactionRow buildRow(
      LocalDate txDate,
      LocalDate bookingDate,
      String rawDescription,
      BigDecimal amount,
      String currency) {
    String cleanedDesc = rawDescription == null ? "" : rawDescription.trim().replaceAll("\\s+", " ");
    if (cleanedDesc.isEmpty()) {
      cleanedDesc = "Bank transaction";
    }
    return new ParsedTransactionRow(
        txDate,
        bookingDate != null ? bookingDate : txDate,
        cleanedDesc,
        ExpenseSupport.scale2(amount),
        normalizeCurrencyToken(currency, "PLN"));
  }

  static String combineParts(String... parts) {
    StringBuilder sb = new StringBuilder();
    for (String part : parts) {
      if (part == null || part.isBlank()) {
        continue;
      }
      String trimmed = part.trim();
      if (sb.isEmpty()) {
        sb.append(trimmed);
      } else if (!sb.toString().toLowerCase(Locale.ROOT).contains(trimmed.toLowerCase(Locale.ROOT))) {
        sb.append(" / ").append(trimmed);
      }
    }
    return sb.toString();
  }

  static void appendSpace(StringBuilder sb, String part) {
    if (!sb.isEmpty()) {
      sb.append(' ');
    }
    sb.append(part);
  }

  static String normalizeHeaderName(String header) {
    if (header == null) {
      return "";
    }
    String stripped = header.trim().replaceFirst("^#+", "").trim();
    return ExpenseSupport.toAsciiLower(stripped).replaceAll("\\s+", " ");
  }

  private static Map<String, Integer> buildMonthMap() {
    Map<String, Integer> map = new LinkedHashMap<>();
    map.put("jan", 1); map.put("sty", 1);
    map.put("feb", 2); map.put("lut", 2);
    map.put("mar", 3);
    map.put("apr", 4); map.put("kwi", 4);
    map.put("may", 5); map.put("maj", 5);
    map.put("jun", 6); map.put("cze", 6);
    map.put("jul", 7); map.put("lip", 7);
    map.put("aug", 8); map.put("sie", 8);
    map.put("sep", 9); map.put("wrz", 9);
    map.put("oct", 10); map.put("paz", 10);
    map.put("nov", 11); map.put("lis", 11);
    map.put("dec", 12); map.put("gru", 12);
    return Map.copyOf(map);
  }
}
