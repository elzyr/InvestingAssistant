package pl.investassist.expense.parser;

import static pl.investassist.expense.parser.StatementValueParser.CURRENCY_CODES;
import static pl.investassist.expense.parser.StatementValueParser.LEADING_DATE_PATTERN;
import static pl.investassist.expense.parser.StatementValueParser.PDF_MONEY_TOKEN_PATTERN;
import static pl.investassist.expense.parser.StatementValueParser.extractCurrencyFromText;
import static pl.investassist.expense.parser.StatementValueParser.parseAmount;
import static pl.investassist.expense.parser.StatementValueParser.parseDate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.enums.BankProfile;

final class StatementMetadataExtractor {

  private static final Pattern OWN_ACCOUNT_PATTERN = Pattern.compile(
      "(?:numer rachunku|nr rachunku|rachunek|numer konta|nr konta|account number|iban)"
          + "\\D{0,30}?((?:[a-z]{2}\\s?)?\\d{2}(?:[ ]?\\d{4}){3,6}(?:[ ]?\\d{1,4})?)");
  private static final int ACCOUNT_HEADER_LINES = 40;
  private static final Pattern PERIOD_RANGE_PATTERN = Pattern.compile(
      "(\\d{4}-\\d{2}-\\d{2}|\\d{2}[./-]\\d{2}[./-]\\d{4})\\s*(?:-|–|do|to)\\s*(\\d{4}-\\d{2}-\\d{2}|\\d{2}[./-]\\d{2}[./-]\\d{4})",
      Pattern.CASE_INSENSITIVE);
  private static final Pattern INLINE_DATE_PATTERN = Pattern.compile(
      "\\b(?:\\d{4}-\\d{2}-\\d{2}|\\d{2}[./-]\\d{2}[./-]\\d{4})\\b");
  private static final Pattern OPENING_LABEL_PATTERN = Pattern.compile(
      "(?:saldo poczatkowe|saldo otwarcia|opening balance|balance brought forward)");
  private static final Pattern CLOSING_LABEL_PATTERN = Pattern.compile(
      "(?:saldo koncowe|saldo zamkniecia|closing balance|balance carried forward)");
  private static final Pattern FLEXIBLE_MONEY_PATTERN = Pattern.compile(
      "([+\\-\\u2212\\u2013\\u2014]?\\s*\\(?\\s*(?:[$€£]\\s*)?(?:\\d{1,3}(?:[ \\u00A0\\u202F.,]\\d{3}){1,6}+|\\d+)(?:[.,]\\d{1,2})?\\s*\\)?)(?:\\s*(" + CURRENCY_CODES + "|zł|zl|[$€£]))?",
      Pattern.CASE_INSENSITIVE);
  static final Pattern LONG_WHITESPACE_PATTERN =
      Pattern.compile("[\\s\\u00A0\\u202F]{3,}");
  static final int MAX_LINE_LENGTH = 2000;

  private StatementMetadataExtractor() {}

  // The statement owner's account number from the header, used to tell accounts apart
  static String findAccountNumber(String statementText) {
    if (statementText == null) {
      return null;
    }
    StringBuilder header = new StringBuilder();
    String[] lines = statementText.split("\\r?\\n", ACCOUNT_HEADER_LINES + 1);
    for (int i = 0; i < Math.min(lines.length, ACCOUNT_HEADER_LINES); i++) {
      if (LEADING_DATE_PATTERN.matcher(lines[i]).find()) {
        break;
      }
      if (lines[i].length() <= MAX_LINE_LENGTH) {
        header.append(lines[i]).append('\n');
      }
    }
    Matcher m = OWN_ACCOUNT_PATTERN.matcher(ExpenseSupport.toAsciiLower(header.toString()));
    return m.find() ? m.group(1).replaceAll("[^0-9]", "") : null;
  }

  static String[] normalizeLines(String[] rawLines, List<String> warnings) {
    String[] lines = new String[rawLines.length];
    for (int i = 0; i < rawLines.length; i++) {
      // Long whitespace runs make the money patterns quadratic
      String line = LONG_WHITESPACE_PATTERN.matcher(rawLines[i].trim()).replaceAll("  ");
      if (line.length() > MAX_LINE_LENGTH) {
        warnings.add("Skipped overlong line #" + (i + 1));
        line = "";
      }
      lines[i] = line;
    }
    return lines;
  }

  static ParsedStatement buildParsedStatement(
      BankProfile profile,
      Metadata meta,
      List<ParsedTransactionRow> rows,
      List<BigDecimal> runningBalances,
      boolean allHaveRunningBalance,
      List<String> warnings) {
    String statementCurrency = meta.currency;
    if (statementCurrency == null || statementCurrency.isBlank()) {
      statementCurrency = rows.stream()
          .map(ParsedTransactionRow::currency)
          .filter(c -> c != null && !c.isBlank())
          .findFirst()
          .orElse("PLN");
    }

    BigDecimal openingBalance = meta.openingBalance;
    BigDecimal closingBalance = meta.closingBalance;
    if ((openingBalance == null || closingBalance == null)
        && allHaveRunningBalance
        && !rows.isEmpty()
        && runningBalances.size() == rows.size()
        && hasSingleCurrency(rows)) {
      BigDecimal[] inferred = inferBalancesFromRunning(rows, runningBalances);
      if (openingBalance == null) {
        openingBalance = inferred[0];
      }
      if (closingBalance == null) {
        closingBalance = inferred[1];
      }
    }

    LocalDate[] period = inferPeriod(meta.periodStart, meta.periodEnd, rows);
    return new ParsedStatement(
        profile,
        statementCurrency,
        period[0],
        period[1],
        openingBalance,
        closingBalance,
        List.copyOf(rows),
        List.copyOf(warnings));
  }

  static BankProfile detectProfile(BankProfile hint, String headerContext, List<String> headers) {
    if (hint != null && hint != BankProfile.AUTO) {
      return hint;
    }
    String joinedHeaders = String.join("|", headers);
    String sample = ExpenseSupport.toAsciiLower(
        headerContext.length() > 2500 ? headerContext.substring(0, 2500) : headerContext);

    if (joinedHeaders.contains("started date") && joinedHeaders.contains("completed date")
        && joinedHeaders.contains("state") && joinedHeaders.contains("balance")) {
      return BankProfile.REVOLUT;
    }
    if (joinedHeaders.contains("transferwise id")
        || (joinedHeaders.contains("running balance") && joinedHeaders.contains("total fees"))) {
      return BankProfile.WISE;
    }
    if (joinedHeaders.contains("data operacji") && joinedHeaders.contains("opis operacji")
        && joinedHeaders.contains("saldo po operacji")) {
      return BankProfile.MBANK;
    }
    if (joinedHeaders.contains("data waluty") && joinedHeaders.contains("typ transakcji")) {
      return BankProfile.PKO_BP;
    }
    if (joinedHeaders.contains("dane kontrahenta") && joinedHeaders.contains("data transakcji")) {
      return BankProfile.ING;
    }
    if (joinedHeaders.contains("data ksiegowania") && joinedHeaders.contains("data operacji")
        && joinedHeaders.contains("opis transakcji")) {
      return BankProfile.SANTANDER;
    }
    if (joinedHeaders.contains("data ksiegowania") && joinedHeaders.contains("data waluty")
        && joinedHeaders.contains("nadawca / odbiorca")) {
      return BankProfile.PEKAO;
    }

    if (sample.contains("mbank")) {
      return BankProfile.MBANK;
    }
    if (sample.contains("pko bp") || sample.contains("pko bank polski") || sample.contains("ipko")) {
      return BankProfile.PKO_BP;
    }
    if (sample.contains("ing bank") || sample.contains("moje ing")) {
      return BankProfile.ING;
    }
    if (sample.contains("santander")) {
      return BankProfile.SANTANDER;
    }
    if (sample.contains("bank pekao") || sample.contains("pekao24")) {
      return BankProfile.PEKAO;
    }
    if (sample.contains("revolut")) {
      return BankProfile.REVOLUT;
    }
    if (sample.contains("transferwise") || sample.contains("wise payments")) {
      return BankProfile.WISE;
    }
    return BankProfile.GENERIC;
  }

  static Metadata extractCsvMetadata(String[] lines, int headerLineIndex) {
    List<String> metaLines = new ArrayList<>();
    int limit = Math.min(headerLineIndex, lines.length);
    for (int i = 0; i < limit; i++) {
      metaLines.add(lines[i]);
    }
    for (int i = headerLineIndex + 1; i < lines.length; i++) {
      String raw = lines[i];
      if (raw == null || raw.isBlank()) {
        continue;
      }
      String norm = ExpenseSupport.toAsciiLower(raw);
      if ((OPENING_LABEL_PATTERN.matcher(norm).find() || CLOSING_LABEL_PATTERN.matcher(norm).find())
          && !LEADING_DATE_PATTERN.matcher(raw.trim()).find()) {
        metaLines.add(raw);
      }
    }
    return extractMetadataFromLines(
        normalizeLines(metaLines.toArray(String[]::new), new ArrayList<>()));
  }

  static Metadata extractMetadataFromLines(String[] lines) {
    String currency = null;
    LocalDate periodStart = null;
    LocalDate periodEnd = null;
    BigDecimal openingBalance = null;
    BigDecimal closingBalance = null;

    for (String rawLine : lines) {
      if (rawLine == null || rawLine.isBlank()) {
        continue;
      }
      if (LEADING_DATE_PATTERN.matcher(rawLine.trim()).find()) {
        continue;
      }
      String norm = ExpenseSupport.toAsciiLower(rawLine);

      if (currency == null && (norm.contains("waluta") || norm.contains("currency")
          || norm.contains("wyciag") || norm.contains("saldo"))) {
        currency = extractCurrencyFromText(rawLine);
      }

      if (periodStart == null || periodEnd == null) {
        Matcher pm = PERIOD_RANGE_PATTERN.matcher(rawLine);
        if (pm.find()) {
          LocalDate s = parseDate(pm.group(1));
          LocalDate e = parseDate(pm.group(2));
          if (s != null && e != null) {
            periodStart = s;
            periodEnd = e;
          }
        }
      }

      if (openingBalance == null) {
        BigDecimal parsed = extractLabeledBalance(norm, OPENING_LABEL_PATTERN, CLOSING_LABEL_PATTERN);
        if (parsed != null) {
          openingBalance = parsed;
          if (currency == null) {
            currency = extractCurrencyFromText(rawLine);
          }
        }
      }

      if (closingBalance == null) {
        BigDecimal parsed = extractLabeledBalance(norm, CLOSING_LABEL_PATTERN, OPENING_LABEL_PATTERN);
        if (parsed != null) {
          closingBalance = parsed;
          if (currency == null) {
            currency = extractCurrencyFromText(rawLine);
          }
        }
      }
    }
    return new Metadata(currency, periodStart, periodEnd, openingBalance, closingBalance);
  }

  private static BigDecimal extractLabeledBalance(
      String normLine, Pattern labelPattern, Pattern stopLabelPattern) {
    Matcher labelMatcher = labelPattern.matcher(normLine);
    if (!labelMatcher.find()) {
      return null;
    }
    String slice = normLine.substring(labelMatcher.end());
    Matcher stopMatcher = stopLabelPattern.matcher(slice);
    if (stopMatcher.find()) {
      slice = slice.substring(0, stopMatcher.start());
    }
    slice = INLINE_DATE_PATTERN.matcher(slice).replaceAll(" ");

    Matcher moneyMatcher = PDF_MONEY_TOKEN_PATTERN.matcher(slice);
    if (moneyMatcher.find()) {
      BigDecimal exact = parseAmount(moneyMatcher.group(1));
      if (exact != null) {
        return exact;
      }
    }

    Matcher flex = FLEXIBLE_MONEY_PATTERN.matcher(slice);
    while (flex.find()) {
      BigDecimal candidate = parseAmount(flex.group(1));
      if (candidate != null) {
        return candidate;
      }
    }
    return null;
  }

  private static BigDecimal[] inferBalancesFromRunning(
      List<ParsedTransactionRow> rows, List<BigDecimal> balances) {
    int n = rows.size();
    if (n == 1) {
      BigDecimal opening = balances.get(0).subtract(rows.get(0).amount());
      return new BigDecimal[] {ExpenseSupport.scale2(opening), ExpenseSupport.scale2(balances.get(0))};
    }

    int forwardMatches = 0;
    int reverseMatches = 0;
    BigDecimal tol = new BigDecimal("0.02");
    for (int i = 1; i < n; i++) {
      BigDecimal expectedForward = balances.get(i - 1).add(rows.get(i).amount());
      if (expectedForward.subtract(balances.get(i)).abs().compareTo(tol) <= 0) {
        forwardMatches++;
      }
      BigDecimal expectedReverse = balances.get(i).add(rows.get(i - 1).amount());
      if (expectedReverse.subtract(balances.get(i - 1)).abs().compareTo(tol) <= 0) {
        reverseMatches++;
      }
    }

    if (reverseMatches > forwardMatches) {
      BigDecimal opening = balances.get(n - 1).subtract(rows.get(n - 1).amount());
      BigDecimal closing = balances.get(0);
      return new BigDecimal[] {ExpenseSupport.scale2(opening), ExpenseSupport.scale2(closing)};
    }
    BigDecimal opening = balances.get(0).subtract(rows.get(0).amount());
    BigDecimal closing = balances.get(n - 1);
    return new BigDecimal[] {ExpenseSupport.scale2(opening), ExpenseSupport.scale2(closing)};
  }

  private static boolean hasSingleCurrency(List<ParsedTransactionRow> rows) {
    if (rows.isEmpty()) {
      return false;
    }
    String first = rows.get(0).currency();
    for (ParsedTransactionRow row : rows) {
      if (!first.equalsIgnoreCase(row.currency())) {
        return false;
      }
    }
    return true;
  }

  private static LocalDate[] inferPeriod(
      LocalDate explicitStart, LocalDate explicitEnd, List<ParsedTransactionRow> rows) {
    LocalDate start = explicitStart;
    LocalDate end = explicitEnd;
    for (ParsedTransactionRow row : rows) {
      if (row.txDate() == null) {
        continue;
      }
      if (start == null || row.txDate().isBefore(start)) {
        start = row.txDate();
      }
      if (end == null || row.txDate().isAfter(end)) {
        end = row.txDate();
      }
    }
    return new LocalDate[] {start, end};
  }

  static BankProfile resolveHintOrGeneric(BankProfile hint) {
    return (hint != null && hint != BankProfile.AUTO) ? hint : BankProfile.GENERIC;
  }

  record Metadata(
      String currency,
      LocalDate periodStart,
      LocalDate periodEnd,
      BigDecimal openingBalance,
      BigDecimal closingBalance) {}
}
