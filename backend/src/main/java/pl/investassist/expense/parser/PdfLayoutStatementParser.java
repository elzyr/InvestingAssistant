package pl.investassist.expense.parser;

import static pl.investassist.expense.parser.StatementMetadataExtractor.LONG_WHITESPACE_PATTERN;
import static pl.investassist.expense.parser.StatementMetadataExtractor.MAX_LINE_LENGTH;
import static pl.investassist.expense.parser.StatementMetadataExtractor.buildParsedStatement;
import static pl.investassist.expense.parser.StatementMetadataExtractor.detectProfile;
import static pl.investassist.expense.parser.StatementMetadataExtractor.extractMetadataFromLines;
import static pl.investassist.expense.parser.StatementMetadataExtractor.normalizeLines;
import static pl.investassist.expense.parser.StatementMetadataExtractor.resolveHintOrGeneric;
import static pl.investassist.expense.parser.StatementValueParser.LEADING_DATE_PATTERN;
import static pl.investassist.expense.parser.StatementValueParser.PDF_MONEY_TOKEN_PATTERN;
import static pl.investassist.expense.parser.StatementValueParser.SUMMARY_LABELS;
import static pl.investassist.expense.parser.StatementValueParser.appendSpace;
import static pl.investassist.expense.parser.StatementValueParser.buildRow;
import static pl.investassist.expense.parser.StatementValueParser.containsSummaryLabel;
import static pl.investassist.expense.parser.StatementValueParser.extractCurrencyFromText;
import static pl.investassist.expense.parser.StatementValueParser.normalizeCurrencyToken;
import static pl.investassist.expense.parser.StatementValueParser.parseAmount;
import static pl.investassist.expense.parser.StatementValueParser.parseDate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.enums.BankProfile;
import pl.investassist.expense.parser.StatementMetadataExtractor.Metadata;

final class PdfLayoutStatementParser {

  private static final int PAGE_EDGE_LINES = 6;
  private static final Pattern DAY_MONTH_PATTERN =
      Pattern.compile("(?:0[1-9]|[12]\\d|3[01])\\.(?:0[1-9]|1[0-2])");
  private static final Pattern GROUPED_UNSIGNED_AMOUNT_PATTERN =
      Pattern.compile("\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3}){1,6}[.,]\\d{2}");

  private PdfLayoutStatementParser() {}

  static ParsedStatement parseText(String extractedText, BankProfile profileHint) {
    if (extractedText == null || extractedText.isBlank()) {
      return new ParsedStatement(
          resolveHintOrGeneric(profileHint), "PLN", null, null, null, null, List.of(), List.of());
    }
    List<String> warnings = new ArrayList<>();
    String[] lines = normalizeLines(
        removePageFurniture(extractedText).split("\\r?\\n|\\f"), warnings);
    Metadata meta = extractMetadataFromLines(lines);
    BankProfile profile = detectProfile(profileHint, extractedText, List.of());
    String defaultCurrency = meta.currency() != null ? meta.currency() : "PLN";

    List<ParsedTransactionRow> rows = new ArrayList<>();
    List<BigDecimal> runningBalances = new ArrayList<>();
    PendingRow pending = new PendingRow(defaultCurrency, rows, runningBalances, warnings);

    for (String line : lines) {
      if (line.isEmpty()) {
        continue;
      }

      Matcher dateMatcher = LEADING_DATE_PATTERN.matcher(line);
      if (dateMatcher.find()) {
        LocalDate parsedDate = parseDate(dateMatcher.group(1));
        if (parsedDate != null) {
          pending.flush();

          String remainder = line.substring(dateMatcher.end()).trim();
          LocalDate bookingDate = parsedDate;
          Matcher secondDate = LEADING_DATE_PATTERN.matcher(remainder);
          if (secondDate.find()) {
            LocalDate maybeBooking = parseDate(secondDate.group(1));
            if (maybeBooking != null) {
              bookingDate = maybeBooking;
              remainder = remainder.substring(secondDate.end()).trim();
            }
          }

          if (startsWithSummaryLabel(remainder)) {
            continue;
          }
          pending.reset(parsedDate, bookingDate);
          pending.accept(remainder);
          continue;
        }
      }

      if (isUndatedSummaryLine(line, pending.hasDate() && !pending.hasAmount())) {
        pending.flush();
        continue;
      }

      if (pending.hasDate() && !isNoiseHeaderOrFooter(line)) {
        pending.accept(line);
      }
    }

    pending.flush();
    verifyGroupedAmounts(rows, pending.checks, meta.openingBalance(), warnings);
    return buildParsedStatement(profile, meta, rows, runningBalances, pending.allHaveRunningBalance, warnings);
  }

  // Drops lines repeated at the top or bottom of every page (headers and footers)
  private static String removePageFurniture(String text) {
    String[] pages = text.split("\f");
    if (pages.length < 2) {
      return text;
    }
    List<String[]> pageLines = new ArrayList<>(pages.length);
    Map<String, Integer> pagesWithLine = new HashMap<>();
    for (String page : pages) {
      String[] lines = page.strip().split("\\r?\\n");
      pageLines.add(lines);
      Set<String> edge = new HashSet<>();
      for (int i = 0; i < lines.length; i++) {
        if (isPageEdge(i, lines.length)) {
          edge.add(furnitureKey(lines[i]));
        }
      }
      edge.forEach(key -> pagesWithLine.merge(key, 1, Integer::sum));
    }
    int required = Math.max(2, pages.length - 1);
    StringBuilder out = new StringBuilder();
    for (int page = 0; page < pageLines.size(); page++) {
      String[] lines = pageLines.get(page);
      for (int i = 0; i < lines.length; i++) {
        // The first page keeps its header, which carries balances and the period
        boolean repeated = page > 0 || i >= lines.length - PAGE_EDGE_LINES;
        if (repeated
            && isPageEdge(i, lines.length)
            && pagesWithLine.getOrDefault(furnitureKey(lines[i]), 0) >= required
            && !LEADING_DATE_PATTERN.matcher(lines[i]).find()
            && !PDF_MONEY_TOKEN_PATTERN.matcher(furnitureProbe(lines[i])).find()) {
          continue;
        }
        out.append(lines[i]).append('\n');
      }
    }
    return out.toString();
  }

  private static boolean isPageEdge(int index, int lineCount) {
    return index < PAGE_EDGE_LINES || index >= lineCount - PAGE_EDGE_LINES;
  }

  private static String furnitureKey(String line) {
    return line.strip().replaceAll("\\d+", "#");
  }

  private static String furnitureProbe(String line) {
    return line.length() > MAX_LINE_LENGTH
        ? ""
        : LONG_WHITESPACE_PATTERN.matcher(line.strip()).replaceAll("  ");
  }

  // A grouped unsigned amount may have swallowed a number that ends the description
  private static void verifyGroupedAmounts(
      List<ParsedTransactionRow> rows,
      List<RowCheck> checks,
      BigDecimal openingBalance,
      List<String> warnings) {
    for (int i = 0; i < rows.size(); i++) {
      RowCheck check = checks.get(i);
      if (check.alternatives == null) {
        continue;
      }
      ParsedTransactionRow row = rows.get(i);
      List<BigDecimal> expected = new ArrayList<>(2);
      if (check.balance != null) {
        BigDecimal previous = i > 0 ? checks.get(i - 1).balance : openingBalance;
        BigDecimal next = i + 1 < rows.size() ? checks.get(i + 1).balance : openingBalance;
        if (previous != null) {
          expected.add(check.balance.subtract(previous));
        }
        if (next != null) {
          expected.add(check.balance.subtract(next));
        }
      }
      if (expected.stream().anyMatch(e -> e.abs().compareTo(row.amount().abs()) == 0)) {
        continue;
      }
      ParsedTransactionRow corrected = null;
      for (AmountAlternative alternative : check.alternatives) {
        for (BigDecimal e : expected) {
          if (corrected == null && e.abs().compareTo(alternative.amount) == 0) {
            corrected = buildRow(
                row.txDate(),
                row.bookingDate(),
                row.rawDescription() + " " + alternative.descriptionSuffix,
                e,
                row.currency());
          }
        }
      }
      if (corrected != null) {
        rows.set(i, corrected);
      } else {
        warnings.add("Check amount " + row.amount().toPlainString() + " dated " + row.txDate()
            + ": it may include a number from the description");
      }
    }
  }

  private static List<MoneyMatch> findPdfMoneyMatches(String text) {
    List<MoneyMatch> matches = new ArrayList<>();
    Matcher m = PDF_MONEY_TOKEN_PATTERN.matcher(text);
    while (m.find()) {
      BigDecimal parsed = parseAmount(m.group(1));
      if (parsed != null) {
        String curr = normalizeCurrencyToken(m.group(2), null);
        if (curr == null) {
          curr = extractCurrencyFromText(m.group(1));
        }
        matches.add(new MoneyMatch(m.start(), m.end(), m.group(1).strip(), parsed, curr));
      }
    }
    return matches;
  }

  // Amount and balance columns: the last group of money tokens separated only by blanks
  private static List<MoneyMatch> columnAmounts(String text, List<MoneyMatch> matches) {
    if (matches.isEmpty()) {
      return matches;
    }
    int first = matches.size() - 1;
    while (first > 0 && isColumnGap(text, matches.get(first - 1).endIndex, matches.get(first).startIndex)) {
      first--;
    }
    List<MoneyMatch> columns = matches.subList(first, matches.size());
    while (!columns.isEmpty()
        && columns.get(0).looksLikeDate()
        && (columns.size() == 1 || columns.get(1).isSigned())) {
      columns = columns.subList(1, columns.size());
    }
    return columns;
  }

  private static boolean isColumnGap(String text, int from, int to) {
    for (int i = from; i < to; i++) {
      char ch = text.charAt(i);
      if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch) && ch != ';' && ch != '|') {
        return false;
      }
    }
    return true;
  }

  private static List<AmountAlternative> shorterAmounts(MoneyMatch match) {
    if (!GROUPED_UNSIGNED_AMOUNT_PATTERN.matcher(match.token).matches()) {
      return null;
    }
    List<AmountAlternative> alternatives = new ArrayList<>();
    for (int i = 1; i < match.token.length(); i++) {
      if (!Character.isDigit(match.token.charAt(i - 1)) && match.token.charAt(i) != '0') {
        BigDecimal amount = parseAmount(match.token.substring(i));
        if (amount != null) {
          alternatives.add(new AmountAlternative(amount, match.token.substring(0, i - 1)));
        }
      }
    }
    return alternatives;
  }

  private static boolean startsWithSummaryLabel(String line) {
    String norm = ExpenseSupport.toAsciiLower(line);
    int start = 0;
    while (start < norm.length() && !Character.isLetter(norm.charAt(start))) {
      start++;
    }
    String text = norm.substring(start);
    return SUMMARY_LABELS.stream().anyMatch(text::startsWith);
  }

  private static boolean isUndatedSummaryLine(String line, boolean awaitingAmount) {
    if (startsWithSummaryLabel(line)) {
      return true;
    }
    return !awaitingAmount && containsSummaryLabel(line) && !findPdfMoneyMatches(line).isEmpty();
  }

  private static boolean isNoiseHeaderOrFooter(String line) {
    String norm = ExpenseSupport.toAsciiLower(line);
    return norm.startsWith("strona ")
        || norm.startsWith("page ")
        || norm.startsWith("data operacji")
        || norm.startsWith("wyciag ")
        || norm.startsWith("mbank s.a.");
  }

  private static final class PendingRow {
    private final String defaultCurrency;
    private final List<ParsedTransactionRow> rows;
    private final List<BigDecimal> runningBalances;
    private final List<String> warnings;
    private final List<RowCheck> checks = new ArrayList<>();
    private LocalDate txDate;
    private LocalDate bookingDate;
    private final StringBuilder description = new StringBuilder();
    private BigDecimal amount;
    private String currency;
    private BigDecimal balance;
    private List<AmountAlternative> alternatives;
    private Fallback fallback;
    private boolean allHaveRunningBalance = true;

    private PendingRow(
        String defaultCurrency,
        List<ParsedTransactionRow> rows,
        List<BigDecimal> runningBalances,
        List<String> warnings) {
      this.defaultCurrency = defaultCurrency;
      this.rows = rows;
      this.runningBalances = runningBalances;
      this.warnings = warnings;
    }

    boolean hasDate() {
      return txDate != null;
    }

    boolean hasAmount() {
      return amount != null;
    }

    void reset(LocalDate txDate, LocalDate bookingDate) {
      this.txDate = txDate;
      this.bookingDate = bookingDate;
      this.description.setLength(0);
      this.amount = null;
      this.currency = null;
      this.balance = null;
      this.alternatives = null;
      this.fallback = null;
    }

    void accept(String text) {
      if (!hasAmount()) {
        List<MoneyMatch> columns = columnAmounts(text, findPdfMoneyMatches(text));
        if (!columns.isEmpty()) {
          MoneyMatch last = columns.get(columns.size() - 1);
          String descPart = text.substring(0, amountColumn(columns).startIndex).trim();
          if (isColumnGap(text, last.endIndex, text.length())) {
            appendDescription(descPart);
            applyAmounts(columns);
            return;
          }
          // Amount followed by text: use it only if no column amount shows up later
          if (fallback == null) {
            int from = description.length();
            appendDescription(text);
            fallback = new Fallback(columns, from, description.length(), descPart);
            return;
          }
        }
      }
      appendDescription(text);
    }

    void flush() {
      if (txDate != null && amount == null && fallback != null) {
        String prefix = fallback.from > 0 && !fallback.descPart.isEmpty()
            ? " " + fallback.descPart
            : fallback.descPart;
        description.replace(fallback.from, fallback.to, prefix);
        applyAmounts(fallback.columns);
      }
      if (txDate != null && amount != null) {
        rows.add(buildRow(
            txDate,
            bookingDate,
            description.toString(),
            amount,
            currency != null ? currency : defaultCurrency));
        checks.add(new RowCheck(balance, alternatives));
        if (balance != null) {
          runningBalances.add(balance);
        } else {
          allHaveRunningBalance = false;
        }
      } else if (txDate != null) {
        warnings.add("Skipped line without amount dated " + txDate);
      }
      reset(null, null);
    }

    private MoneyMatch amountColumn(List<MoneyMatch> columns) {
      MoneyMatch last = columns.get(columns.size() - 1);
      if (columns.size() < 2) {
        return last;
      }
      MoneyMatch secondLast = columns.get(columns.size() - 2);
      String lastCurr = last.currency != null ? last.currency : defaultCurrency;
      boolean foreignThenSettled =
          secondLast.currency != null && !secondLast.currency.equalsIgnoreCase(lastCurr);
      return foreignThenSettled ? last : secondLast;
    }

    private void applyAmounts(List<MoneyMatch> columns) {
      MoneyMatch txMatch = amountColumn(columns);
      MoneyMatch last = columns.get(columns.size() - 1);
      this.balance = txMatch == last ? null : last.amount;
      this.amount = txMatch.amount;
      this.currency = txMatch.currency != null ? txMatch.currency : defaultCurrency;
      this.alternatives = shorterAmounts(txMatch);
    }

    private void appendDescription(String text) {
      if (!text.isEmpty()) {
        appendSpace(this.description, text);
      }
    }
  }

  private record Fallback(List<MoneyMatch> columns, int from, int to, String descPart) {}

  private record RowCheck(BigDecimal balance, List<AmountAlternative> alternatives) {}

  private record AmountAlternative(BigDecimal amount, String descriptionSuffix) {}

  private record MoneyMatch(
      int startIndex, int endIndex, String token, BigDecimal amount, String currency) {
    boolean isSigned() {
      return !token.isEmpty() && !Character.isDigit(token.charAt(0)) && "$€£".indexOf(token.charAt(0)) < 0;
    }

    boolean looksLikeDate() {
      return currency == null && DAY_MONTH_PATTERN.matcher(token).matches();
    }
  }
}
