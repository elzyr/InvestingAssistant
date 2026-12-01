package pl.investassist.expense.parser;

import static pl.investassist.expense.parser.PdfLayoutStatementParser.parseText;
import static pl.investassist.expense.parser.StatementMetadataExtractor.buildParsedStatement;
import static pl.investassist.expense.parser.StatementMetadataExtractor.detectProfile;
import static pl.investassist.expense.parser.StatementMetadataExtractor.extractCsvMetadata;
import static pl.investassist.expense.parser.StatementMetadataExtractor.resolveHintOrGeneric;
import static pl.investassist.expense.parser.StatementValueParser.appendSpace;
import static pl.investassist.expense.parser.StatementValueParser.buildRow;
import static pl.investassist.expense.parser.StatementValueParser.combineParts;
import static pl.investassist.expense.parser.StatementValueParser.containsSummaryLabel;
import static pl.investassist.expense.parser.StatementValueParser.extractCurrencyFromText;
import static pl.investassist.expense.parser.StatementValueParser.normalizeCurrencyToken;
import static pl.investassist.expense.parser.StatementValueParser.normalizeHeaderName;
import static pl.investassist.expense.parser.StatementValueParser.parseAmount;
import static pl.investassist.expense.parser.StatementValueParser.parseDate;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import pl.investassist.expense.enums.BankProfile;
import pl.investassist.expense.parser.StatementMetadataExtractor.Metadata;

final class CsvStatementParser {

  private static final Charset WINDOWS_1250 = Charset.forName("windows-1250");
  private static final Charset ISO_8859_2 = Charset.forName("ISO-8859-2");
  private static final int MAX_RECORD_LINES = 20;

  private CsvStatementParser() {}

  static ParsedStatement parseCsv(byte[] csvBytes, BankProfile profileHint) {
    if (csvBytes == null || csvBytes.length == 0) {
      return new ParsedStatement(
          resolveHintOrGeneric(profileHint), "PLN", null, null, null, null, List.of(), List.of());
    }
    String text = decodeCsvBytes(csvBytes);
    String[] rawLines = text.split("\\r?\\n", -1);

    HeaderInfo headerInfo = findCsvHeader(rawLines);
    if (headerInfo == null) {
      return parseText(text, profileHint);
    }
    Metadata meta = extractCsvMetadata(rawLines, headerInfo.lineIndex);

    String preambleText = joinLines(rawLines, headerInfo.lineIndex + 1);
    BankProfile profile = detectProfile(profileHint, preambleText, headerInfo.normalizedColumns);
    List<String> warnings = new ArrayList<>();
    List<List<String>> dataRows = parseCsvRecords(
        rawLines, headerInfo.lineIndex + 1, headerInfo.delimiter,
        headerInfo.normalizedColumns.size(), warnings);

    List<ParsedTransactionRow> rows = new ArrayList<>();
    List<BigDecimal> runningBalances = new ArrayList<>();
    boolean allHaveRunningBalance;

    if (hasRevolutSchema(headerInfo.columnIndex)) {
      allHaveRunningBalance = parseRevolutRows(
          headerInfo.columnIndex, dataRows, rows, runningBalances, warnings);
    } else if (hasWiseSchema(headerInfo.columnIndex)) {
      allHaveRunningBalance = parseWiseRows(
          headerInfo.columnIndex, dataRows, rows, runningBalances, warnings);
    } else {
      allHaveRunningBalance = parseGenericCsvRows(
          headerInfo, dataRows, meta.currency(), rows, runningBalances, warnings);
    }

    return buildParsedStatement(profile, meta, rows, runningBalances, allHaveRunningBalance, warnings);
  }

  private static boolean hasRevolutSchema(Map<String, Integer> colIdx) {
    return colIdx.containsKey("started date")
        && colIdx.containsKey("completed date")
        && colIdx.containsKey("amount")
        && colIdx.containsKey("state");
  }

  private static boolean hasWiseSchema(Map<String, Integer> colIdx) {
    return colIdx.containsKey("transferwise id")
        || (colIdx.containsKey("running balance") && colIdx.containsKey("total fees")
            && colIdx.containsKey("date") && colIdx.containsKey("amount"));
  }

  private static boolean parseRevolutRows(
      Map<String, Integer> colIdx,
      List<List<String>> dataRows,
      List<ParsedTransactionRow> outRows,
      List<BigDecimal> runningBalances,
      List<String> warnings) {
    Integer typeIdx = findCol(colIdx, "type");
    Integer startedIdx = findCol(colIdx, "started date");
    Integer completedIdx = findCol(colIdx, "completed date");
    Integer descIdx = findCol(colIdx, "description");
    Integer amountIdx = findCol(colIdx, "amount");
    Integer feeIdx = findCol(colIdx, "fee");
    Integer currencyIdx = findCol(colIdx, "currency");
    Integer stateIdx = findCol(colIdx, "state");
    Integer balanceIdx = findCol(colIdx, "balance");

    boolean allHaveBalance = true;
    for (int i = 0; i < dataRows.size(); i++) {
      List<String> row = dataRows.get(i);
      if (isRowEmpty(row)) {
        continue;
      }
      String state = getCell(row, stateIdx).toUpperCase(Locale.ROOT);
      if (!state.isEmpty() && !state.equals("COMPLETED")) {
        continue;
      }
      LocalDate txDate = parseDate(getCell(row, completedIdx));
      if (txDate == null) {
        txDate = parseDate(getCell(row, startedIdx));
      }
      LocalDate bookingDate = parseDate(getCell(row, completedIdx));
      if (bookingDate == null) {
        bookingDate = txDate;
      }
      BigDecimal amount = parseAmount(getCell(row, amountIdx));
      if (txDate == null || amount == null) {
        warnings.add("Skipped unparsed Revolut row #" + (i + 1));
        continue;
      }
      BigDecimal fee = parseAmount(getCell(row, feeIdx));
      BigDecimal netAmount = fee != null && fee.compareTo(BigDecimal.ZERO) > 0
          ? amount.subtract(fee)
          : amount;
      String desc = getCell(row, descIdx);
      String type = getCell(row, typeIdx);
      if (desc.isEmpty()) {
        desc = type.isEmpty() ? "Revolut transaction" : type;
      }
      String currency = normalizeCurrencyToken(getCell(row, currencyIdx), "EUR");
      outRows.add(buildRow(txDate, bookingDate, desc, netAmount, currency));

      BigDecimal bal = parseAmount(getCell(row, balanceIdx));
      if (bal != null) {
        runningBalances.add(bal);
      } else {
        allHaveBalance = false;
      }
    }
    return allHaveBalance;
  }

  private static boolean parseWiseRows(
      Map<String, Integer> colIdx,
      List<List<String>> dataRows,
      List<ParsedTransactionRow> outRows,
      List<BigDecimal> runningBalances,
      List<String> warnings) {
    Integer dateIdx = findCol(colIdx, "date");
    Integer amountIdx = findCol(colIdx, "amount");
    Integer currencyIdx = findCol(colIdx, "currency");
    Integer descIdx = findCol(colIdx, "description");
    Integer refIdx = findCol(colIdx, "payment reference");
    Integer merchantIdx = findCol(colIdx, "merchant");
    Integer balanceIdx = findCol(colIdx, "running balance", "balance");

    boolean allHaveBalance = true;
    for (int i = 0; i < dataRows.size(); i++) {
      List<String> row = dataRows.get(i);
      if (isRowEmpty(row)) {
        continue;
      }
      LocalDate txDate = parseDate(getCell(row, dateIdx));
      BigDecimal amount = parseAmount(getCell(row, amountIdx));
      if (txDate == null || amount == null) {
        warnings.add("Skipped unparsed Wise row #" + (i + 1));
        continue;
      }
      String desc = combineParts(
          getCell(row, merchantIdx),
          getCell(row, descIdx),
          getCell(row, refIdx));
      if (desc.isEmpty()) {
        desc = "Wise transaction";
      }
      String currency = normalizeCurrencyToken(getCell(row, currencyIdx), "EUR");
      outRows.add(buildRow(txDate, txDate, desc, amount, currency));

      BigDecimal bal = parseAmount(getCell(row, balanceIdx));
      if (bal != null) {
        runningBalances.add(bal);
      } else {
        allHaveBalance = false;
      }
    }
    return allHaveBalance;
  }

  private static boolean parseGenericCsvRows(
      HeaderInfo header,
      List<List<String>> dataRows,
      String defaultCurrency,
      List<ParsedTransactionRow> outRows,
      List<BigDecimal> runningBalances,
      List<String> warnings) {
    Map<String, Integer> colIdx = header.columnIndex;
    Integer txDateIdx = findCol(colIdx,
        "data operacji", "data transakcji", "date", "transaction date", "operation date", "started date", "data");
    Integer bookingDateIdx = findCol(colIdx,
        "data ksiegowania", "data waluty", "booking date", "value date", "completed date");
    if (txDateIdx == null) {
      txDateIdx = bookingDateIdx;
    }

    Set<Integer> dateExcluded = excluded(txDateIdx, bookingDateIdx);
    Integer descIdx = findCol(colIdx, true, dateExcluded,
        "opis operacji", "opis transakcji", "description", "opis", "tytul", "details", "title", "merchant");
    Integer counterpartyIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, descIdx),
        "nadawca / odbiorca", "nadawca/odbiorca", "dane kontrahenta", "kontrahent", "nadawca", "odbiorca", "counterparty", "payee");
    Integer txTypeIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, descIdx, counterpartyIdx),
        "typ transakcji", "typ operacji");
    Integer titleIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, descIdx, counterpartyIdx, txTypeIdx),
        "tytul", "title", "szczegoly", "details");

    Integer debitIdx = findCol(colIdx, true, dateExcluded,
        "obciazenia", "obciazenie", "obciazen", "debit", "outflow", "wydatek");
    Integer creditIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, debitIdx),
        "uznania", "uznanie", "uznan", "credit", "inflow", "wplyw");
    Integer amountIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, debitIdx, creditIdx),
        "kwota", "kwota operacji", "kwota transakcji", "kwota w walucie rachunku", "amount");
    Integer balanceIdx = findCol(colIdx, true, excluded(txDateIdx, bookingDateIdx, debitIdx, creditIdx, amountIdx),
        "saldo po operacji", "saldo po transakcji", "saldo", "balance", "running balance");
    Integer currencyIdx = findCol(colIdx, true,
        excluded(txDateIdx, bookingDateIdx, debitIdx, creditIdx, amountIdx, balanceIdx),
        "waluta", "currency", "waluta transakcji");

    boolean allHaveBalance = true;
    String fallbackCurrency = defaultCurrency != null ? defaultCurrency : "PLN";

    for (int i = 0; i < dataRows.size(); i++) {
      List<String> row = dataRows.get(i);
      if (isRowEmpty(row)) {
        continue;
      }
      String firstCell = row.get(0).trim();
      LocalDate txDate = parseDate(getCell(row, txDateIdx));
      if (txDate == null) {
        txDate = parseDate(getCell(row, bookingDateIdx));
      }
      LocalDate bookingDate = parseDate(getCell(row, bookingDateIdx));
      if (bookingDate == null) {
        bookingDate = txDate;
      }

      String rawAmountCell = getCell(row, amountIdx);
      BigDecimal amount = parseAmount(rawAmountCell);
      if (amount == null && (debitIdx != null || creditIdx != null)) {
        String debitRaw = getCell(row, debitIdx);
        String creditRaw = getCell(row, creditIdx);
        BigDecimal debit = parseAmount(debitRaw);
        BigDecimal credit = parseAmount(creditRaw);
        if (credit != null && credit.compareTo(BigDecimal.ZERO) != 0) {
          amount = credit.abs();
          rawAmountCell = creditRaw;
        } else if (debit != null && debit.compareTo(BigDecimal.ZERO) != 0) {
          amount = debit.abs().negate();
          rawAmountCell = debitRaw;
        }
      }

      if (txDate == null || amount == null) {
        if (!containsSummaryLabel(firstCell) && firstCell.chars().anyMatch(Character::isDigit)) {
          warnings.add("Skipped unparsed CSV row #" + (i + 1));
        }
        continue;
      }

      String desc = combineParts(
          getCell(row, txTypeIdx),
          getCell(row, counterpartyIdx),
          getCell(row, descIdx),
          getCell(row, titleIdx));
      desc = appendUnnamedCells(desc, row, header.normalizedColumns);
      if (desc.isEmpty()) {
        desc = "Bank transaction";
      }

      String rowCurrency = normalizeCurrencyToken(getCell(row, currencyIdx), null);
      if (rowCurrency == null) {
        rowCurrency = extractCurrencyFromText(rawAmountCell);
      }
      if (rowCurrency == null) {
        rowCurrency = fallbackCurrency;
      }

      outRows.add(buildRow(txDate, bookingDate, desc, amount, rowCurrency));

      BigDecimal bal = parseAmount(getCell(row, balanceIdx));
      if (bal != null) {
        runningBalances.add(bal);
      } else {
        allHaveBalance = false;
      }
    }
    return allHaveBalance;
  }

  // Some banks (e.g. PKO) spread the description over columns without a header
  private static String appendUnnamedCells(String desc, List<String> row, List<String> columns) {
    StringBuilder out = new StringBuilder(desc);
    for (int i = 0; i < row.size(); i++) {
      boolean unnamed = i >= columns.size() || columns.get(i).isBlank();
      String cell = row.get(i).trim();
      if (unnamed && !cell.isEmpty()) {
        appendSpace(out, cell);
      }
    }
    return out.toString();
  }

  private static String decodeCsvBytes(byte[] bytes) {
    int offset = 0;
    if (bytes.length >= 3
        && (bytes[0] & 0xFF) == 0xEF
        && (bytes[1] & 0xFF) == 0xBB
        && (bytes[2] & 0xFF) == 0xBF) {
      offset = 3;
      return new String(bytes, offset, bytes.length - offset, StandardCharsets.UTF_8);
    }

    CharsetDecoder utf8Decoder = StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
    try {
      return utf8Decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
    } catch (CharacterCodingException ignored) {
      Charset legacyCharset = selectPolishLegacyCharset(bytes, offset);
      return new String(bytes, offset, bytes.length - offset, legacyCharset);
    }
  }

  private static Charset selectPolishLegacyCharset(byte[] bytes, int offset) {
    int cp1250Score = 0;
    int iso88592Score = 0;
    for (int i = offset; i < bytes.length; i++) {
      int b = bytes[i] & 0xFF;
      switch (b) {
        case 0x8C, 0x8F, 0x9C, 0x9F, 0xA5, 0xB9 -> cp1250Score++;
        case 0xA1, 0xA6, 0xAC, 0xB1, 0xB6, 0xBC -> iso88592Score++;
        default -> {}
      }
    }
    return iso88592Score > cp1250Score ? ISO_8859_2 : WINDOWS_1250;
  }

  private static HeaderInfo findCsvHeader(String[] lines) {
    int maxScan = Math.min(lines.length, 60);
    for (int i = 0; i < maxScan; i++) {
      String line = lines[i];
      if (line == null || line.isBlank()) {
        continue;
      }
      char delimiter = detectDelimiter(line);
      if (delimiter == 0) {
        continue;
      }
      List<String> cells = splitCsvLine(line, delimiter);
      if (cells.size() < 3) {
        continue;
      }
      List<String> normalized = new ArrayList<>(cells.size());
      Map<String, Integer> indexMap = new LinkedHashMap<>();
      boolean hasDateCol = false;
      boolean hasAmountOrDescCol = false;
      for (int c = 0; c < cells.size(); c++) {
        String norm = normalizeHeaderName(cells.get(c));
        normalized.add(norm);
        if (!norm.isEmpty()) {
          indexMap.putIfAbsent(norm, c);
        }
        if (norm.contains("data") || norm.contains("date")) {
          hasDateCol = true;
        }
        if (norm.contains("kwota") || norm.contains("amount")
            || norm.contains("opis") || norm.contains("description")
            || norm.contains("debit") || norm.contains("credit")
            || norm.contains("obciazenia") || norm.contains("uznania")
            || norm.contains("tytul")) {
          hasAmountOrDescCol = true;
        }
      }
      if (hasDateCol && hasAmountOrDescCol) {
        return new HeaderInfo(i, delimiter, normalized, indexMap);
      }
    }
    return null;
  }

  private static char detectDelimiter(String line) {
    int semi = countOutsideQuotes(line, ';');
    int comma = countOutsideQuotes(line, ',');
    int tab = countOutsideQuotes(line, '\t');
    if (semi >= 2 && semi >= comma && semi >= tab) {
      return ';';
    }
    if (comma >= 2 && comma >= tab) {
      return ',';
    }
    if (tab >= 2) {
      return '\t';
    }
    return 0;
  }

  private static int countOutsideQuotes(String line, char target) {
    boolean inQuotes = false;
    int count = 0;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (ch == '"') {
        inQuotes = !inQuotes;
      } else if (!inQuotes && ch == target) {
        count++;
      }
    }
    return count;
  }

  private static List<List<String>> parseCsvRecords(
      String[] lines, int startLine, char delimiter, int columnCount, List<String> warnings) {
    List<List<String>> records = new ArrayList<>();
    StringBuilder current = new StringBuilder();

    for (int i = startLine; i < lines.length; i++) {
      if (lines[i].isBlank()) {
        continue;
      }
      current.setLength(0);
      current.append(lines[i]);
      int end = i;
      boolean inQuotes = hasUnclosedQuotes(current);
      while (inQuotes
          && end + 1 < lines.length
          && end - i + 1 < MAX_RECORD_LINES
          && !looksLikeRecord(lines[end + 1], delimiter, columnCount)) {
        current.append(' ').append(lines[++end]);
        inQuotes = hasUnclosedQuotes(current);
      }
      if (inQuotes) {
        // Stray quote: read this line literally and resume on the next one
        warnings.add("Unmatched quote in CSV line #" + (i + 1) + ", please check this row");
        records.add(Arrays.stream(lines[i].split(Pattern.quote(String.valueOf(delimiter)), -1))
            .map(String::trim)
            .toList());
      } else {
        records.add(splitCsvLine(current.toString(), delimiter));
        i = end;
      }
    }
    return records;
  }

  private static boolean looksLikeRecord(String line, char delimiter, int columnCount) {
    List<String> cells = splitCsvLine(line, delimiter);
    return cells.size() >= columnCount
        && cells.stream().anyMatch(c -> c.length() >= 10 && c.length() <= 19 && parseDate(c) != null);
  }

  private static boolean hasUnclosedQuotes(CharSequence text) {
    return countUnclosedQuotes(text, '\0');
  }

  private static boolean countUnclosedQuotes(CharSequence text, char delimiter) {
    boolean inQuotes = false;
    boolean atFieldStart = true;
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
            i++;
          } else if (delimiter == '\0'
              ? isPotentialClosingQuoteWithoutDelimiter(text, i)
              : isClosingQuote(text, i, delimiter)) {
            inQuotes = false;
          }
        }
      } else {
        if (ch == '"' && atFieldStart) {
          inQuotes = true;
          atFieldStart = false;
        } else if (delimiter != '\0' && ch == delimiter) {
          atFieldStart = true;
        } else if (delimiter == '\0' && (ch == ';' || ch == ',' || ch == '\t')) {
          atFieldStart = true;
        } else if (!Character.isWhitespace(ch)) {
          atFieldStart = false;
        }
      }
    }
    return inQuotes;
  }

  private static boolean isClosingQuote(CharSequence text, int quoteIdx, char delimiter) {
    for (int j = quoteIdx + 1; j < text.length(); j++) {
      char next = text.charAt(j);
      if (next == delimiter) {
        return true;
      }
      if (next != ' ' && next != '\t') {
        return false;
      }
    }
    return true;
  }

  private static boolean isPotentialClosingQuoteWithoutDelimiter(CharSequence text, int quoteIdx) {
    for (int j = quoteIdx + 1; j < text.length(); j++) {
      char next = text.charAt(j);
      if (next == ';' || next == ',' || next == '\t') {
        return true;
      }
      if (next != ' ' && next != '\t') {
        return false;
      }
    }
    return true;
  }

  private static List<String> splitCsvLine(String line, char delimiter) {
    List<String> fields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean inQuotes = false;
    boolean atFieldStart = true;

    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            field.append('"');
            i++;
          } else if (isClosingQuote(line, i, delimiter)) {
            inQuotes = false;
          } else {
            field.append('"');
          }
        } else {
          field.append(ch);
        }
      } else if (ch == '"' && atFieldStart) {
        inQuotes = true;
        atFieldStart = false;
      } else if (ch == delimiter) {
        fields.add(field.toString().trim());
        field.setLength(0);
        atFieldStart = true;
      } else {
        if (!Character.isWhitespace(ch)) {
          atFieldStart = false;
        }
        field.append(ch);
      }
    }
    fields.add(field.toString().trim());
    return fields;
  }

  private static String joinLines(String[] lines, int count) {
    int limit = Math.min(lines.length, count);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < limit; i++) {
      if (lines[i] != null) {
        sb.append(lines[i]).append('\n');
      }
    }
    return sb.toString();
  }

  private static Integer findCol(Map<String, Integer> colIdx, String... candidates) {
    return findCol(colIdx, false, Set.of(), candidates);
  }

  private static Integer findCol(
      Map<String, Integer> colIdx,
      boolean skipDateKeys,
      Set<Integer> excludedIndices,
      String... candidates) {
    for (String candidate : candidates) {
      Integer exact = colIdx.get(candidate);
      if (exact != null && !excludedIndices.contains(exact)) {
        return exact;
      }
    }
    for (String candidate : candidates) {
      for (Map.Entry<String, Integer> entry : colIdx.entrySet()) {
        String key = entry.getKey();
        Integer idx = entry.getValue();
        if (excludedIndices.contains(idx)) {
          continue;
        }
        if (skipDateKeys && (key.contains("date") || key.contains("data"))) {
          continue;
        }
        if (key.contains(candidate)) {
          return idx;
        }
      }
    }
    return null;
  }

  private static Set<Integer> excluded(Integer... indices) {
    Set<Integer> set = new HashSet<>();
    for (Integer idx : indices) {
      if (idx != null) {
        set.add(idx);
      }
    }
    return set;
  }

  private static String getCell(List<String> row, Integer index) {
    if (index == null || index < 0 || index >= row.size()) {
      return "";
    }
    String value = row.get(index);
    return value != null ? value.trim() : "";
  }

  private static boolean isRowEmpty(List<String> row) {
    for (String cell : row) {
      if (cell != null && !cell.isBlank()) {
        return false;
      }
    }
    return true;
  }

  private record HeaderInfo(
      int lineIndex,
      char delimiter,
      List<String> normalizedColumns,
      Map<String, Integer> columnIndex) {}
}
