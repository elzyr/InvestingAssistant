package pl.investassist.expense.parser;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Component;
import pl.investassist.expense.enums.BankProfile;

@Component
public class BankStatementParser {

  public ParsedStatement parseCsv(byte[] csvBytes, BankProfile profileHint) {
    return CsvStatementParser.parseCsv(csvBytes, profileHint).orElseGet(
        () -> PdfLayoutStatementParser.parseText(
            CsvStatementParser.decodeCsvBytes(csvBytes), profileHint));
  }

  public ParsedStatement parseText(String extractedText, BankProfile profileHint) {
    return PdfLayoutStatementParser.parseText(extractedText, profileHint);
  }

  public static String findAccountNumber(String statementText) {
    return StatementMetadataExtractor.findAccountNumber(statementText);
  }

  public static BigDecimal parseAmount(String raw) {
    return StatementValueParser.parseAmount(raw);
  }

  public static LocalDate parseDate(String raw) {
    return StatementValueParser.parseDate(raw);
  }
}
