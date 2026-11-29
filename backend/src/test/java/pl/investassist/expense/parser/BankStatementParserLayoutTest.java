package pl.investassist.expense.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import pl.investassist.expense.enums.BankProfile;

class BankStatementParserLayoutTest {

  private final BankStatementParser parser = new BankStatementParser();

  @Test
  void repeatedPageHeadersAndFootersStayOutOfDescriptions() {
    String text = String.join("\n",
        "Bank Przykladowy S.A.",
        "2026-01-05 Zakup w sklepie -10,00 PLN",
        "Dokument wygenerowany elektronicznie 1/2")
        + "\f"
        + String.join("\n",
        "Bank Przykladowy S.A.",
        "2026-01-06 Zakup w kiosku -5,00 PLN",
        "Dokument wygenerowany elektronicznie 2/2");

    ParsedStatement statement = parser.parseText(text, BankProfile.AUTO);

    assertThat(statement.rows())
        .extracting(ParsedTransactionRow::rawDescription)
        .containsExactly("Zakup w sklepie", "Zakup w kiosku");
  }

  @Test
  void lessCommonCurrenciesAreNotReplacedByTheDefaultOne() {
    ParsedStatement statement = parser.parseText(
        "2026-01-05 Kaffe -45,00 DKK\n2026-01-06 Coffee -4,00 CAD", BankProfile.AUTO);

    assertThat(statement.rows())
        .extracting(ParsedTransactionRow::currency)
        .containsExactly("DKK", "CAD");
  }

  @Test
  void csvColumnsWithoutHeaderAreKeptInTheDescription() {
    String csv = String.join("\n",
        "Data operacji,Opis transakcji,Kwota,Waluta,,",
        "2026-01-05,Tytul: czynsz,-100.00,PLN,Odbiorca: Spoldzielnia,Lokal 4");

    ParsedStatement statement =
        parser.parseCsv(csv.getBytes(StandardCharsets.UTF_8), BankProfile.AUTO);

    assertThat(statement.rows().getFirst().rawDescription())
        .contains("czynsz", "Spoldzielnia", "Lokal 4");
  }

  @Test
  void ownAccountNumberComesFromTheStatementHeaderOnly() {
    assertThat(BankStatementParser.findAccountNumber(
        "#Numer rachunku:\n12 1140 2004 0000 3002 0135 5387\n#Data operacji"))
        .isEqualTo("12114020040000300201355387");
    assertThat(BankStatementParser.findAccountNumber(
        "2026-01-05 Przelew na rachunek 12 1140 2004 0000 3002 0135 5387 -1,00"))
        .isNull();
  }
}
