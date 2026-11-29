package pl.investassist.expense.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.investassist.expense.enums.BankProfile;

class BankStatementParserRegressionTest {

  private final BankStatementParser parser = new BankStatementParser();

  @Test
  void parseText_usesRunningBalanceToSplitDescriptionNumberFromAmount() {
    ParsedStatement parsed = text(
        "Saldo poczatkowe: 5 150,00 PLN",
        "05.01.2024 Czynsz lokal 12 150,00 5 000,00",
        "06.01.2024 Zwrot za bilet 3 200,00 5 200,00");

    assertThat(parsed.rows()).extracting(r -> r.amount().toPlainString())
        .containsExactly("-150.00", "200.00");
    assertThat(parsed.rows().get(0).rawDescription()).isEqualTo("Czynsz lokal 12");
    assertThat(parsed.warnings()).isEmpty();
  }

  @Test
  void parseText_keepsThousandsAmountConfirmedByRunningBalance() {
    ParsedStatement parsed = text(
        "Saldo poczatkowe: 1 000,00 PLN",
        "05.01.2024 Wynagrodzenie 12 150,00 13 150,00");

    assertThat(parsed.rows()).singleElement()
        .satisfies(r -> assertThat(r.amount()).isEqualByComparingTo("12150.00"));
    assertThat(parsed.warnings()).isEmpty();
  }

  @Test
  void parseText_warnsWhenGroupedAmountCannotBeVerified() {
    ParsedStatement parsed = text("05.01.2024 Czynsz lokal 12 150,00 5 000,00");

    assertThat(parsed.rows()).hasSize(1);
    assertThat(parsed.warnings()).singleElement().asString().contains("2024-01-05");
  }

  @Test
  void parseText_ignoresAmountsInsideDescription() {
    ParsedStatement parsed = text("05.01.2024 Oplata 2,00 PLN za przelew -100,00 PLN");

    assertThat(parsed.rows()).singleElement().satisfies(r -> {
      assertThat(r.amount()).isEqualByComparingTo("-100.00");
      assertThat(r.rawDescription()).contains("Oplata 2,00 PLN za przelew");
    });
  }

  @Test
  void parseText_prefersLaterColumnAmountOverMidLineAmount() {
    ParsedStatement parsed = text("05.01.2024 Oplata 2,00 PLN za przelew", "-100,00 PLN");

    assertThat(parsed.rows()).singleElement()
        .satisfies(r -> assertThat(r.amount()).isEqualByComparingTo("-100.00"));
  }

  @Test
  void parseText_fallsBackToAmountFollowedByTextWhenNoOtherAmountExists() {
    ParsedStatement parsed = text("05.01.2024 Sklep -45,00 PLN BLIK");

    assertThat(parsed.rows()).singleElement().satisfies(r -> {
      assertThat(r.amount()).isEqualByComparingTo("-45.00");
      assertThat(r.rawDescription()).isEqualTo("Sklep");
    });
  }

  @Test
  void parseText_doesNotReadDayAndMonthAsAmount() {
    ParsedStatement parsed = text(
        "05.01.2024 Zakup", "Transakcja z 04.01", "-50,00 900,00",
        "06.01.2024 Zakup", "Transakcja z 05.01 -20,00 880,00");

    assertThat(parsed.rows()).extracting(r -> r.amount().toPlainString())
        .containsExactly("-50.00", "-20.00");
    assertThat(parsed.rows().get(0).rawDescription()).contains("04.01");
  }

  @Test
  void parseText_keepsTransactionsMentioningSummaryWords() {
    ParsedStatement parsed = text(
        "05.01.2024 Przelew za podsumowanie -50,00 900,00",
        "06.01.2024 Przelew",
        "za podsumowanie kwartalu",
        "-1,00 899,00",
        "Suma obciazen: 51,00",
        "*** Podsumowanie ***");

    assertThat(parsed.rows()).extracting(r -> r.amount().toPlainString())
        .containsExactly("-50.00", "-1.00");
    assertThat(parsed.rows().get(1).rawDescription()).isEqualTo("Przelew za podsumowanie kwartalu");
  }

  @Test
  void parseText_warnsAboutDatedLineWithoutAmount() {
    ParsedStatement parsed = text("05.01.2024 Przelew bez kwoty", "06.01.2024 X -1,00 899,00");

    assertThat(parsed.rows()).hasSize(1);
    assertThat(parsed.warnings()).singleElement().asString().contains("2024-01-05");
  }

  @Test
  void parseCsv_keepsRowsWithSummaryWordInFirstColumn() {
    ParsedStatement parsed = csv(
        "Opis,Data,Kwota",
        "Podsumowanie projektu,2024-01-01,-10.00",
        "Suma obciazen,,-10.00");

    assertThat(parsed.rows()).singleElement()
        .satisfies(r -> assertThat(r.rawDescription()).isEqualTo("Podsumowanie projektu"));
  }

  @Test
  void parseCsv_recoversRowsAfterStrayQuoteAndWarns() {
    ParsedStatement parsed = csv(
        "Date,Description,Amount",
        "2024-01-01,\"Bar,-10.00",
        "2024-01-03,a,-2.00",
        "2024-01-04,\"b\",-3.00");

    assertThat(parsed.rows()).extracting(r -> r.amount().toPlainString())
        .containsExactly("-10.00", "-2.00", "-3.00");
    assertThat(parsed.warnings()).singleElement().asString().contains("quote");
  }

  @Test
  void parseCsv_recoversFromStrayQuoteAtEndOfFile() {
    ParsedStatement parsed = csv(
        "Description,Amount,Date",
        "\"Bar,-10.00,2024-01-01",
        "a,-2.00,2024-01-03");

    assertThat(parsed.rows()).hasSize(2);
    assertThat(parsed.warnings()).isNotEmpty();
  }

  @Test
  void parseCsv_stillJoinsQuotedMultilineDescription() {
    ParsedStatement parsed = csv(
        "Date,Description,Amount",
        "2024-01-01,\"first line",
        "second line\",-10.00");

    assertThat(parsed.rows()).singleElement()
        .satisfies(r -> assertThat(r.rawDescription()).isEqualTo("first line second line"));
    assertThat(parsed.warnings()).isEmpty();
  }

  @Test
  void parse_handlesHostileInputQuicklyWithoutStackOverflow() {
    String spaces = "2024-01-01 x" + " ".repeat(200_000) + "y";
    String groups = "2024-01-01 x" + " 111".repeat(100_000);
    String separators = "1" + ",1".repeat(100_000);

    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
      text(spaces, groups, "Saldo poczatkowe: " + groups, "2024-01-02 y " + separators);
      csv("Saldo poczatkowe:" + " ".repeat(200_000) + "x",
          "Date,Description,Amount", "2024-01-01,a," + separators);
      assertThat(BankStatementParser.parseAmount(separators)).isNull();
    });
  }

  private ParsedStatement text(String... lines) {
    return parser.parseText(String.join("\n", List.of(lines)), BankProfile.AUTO);
  }

  private ParsedStatement csv(String... lines) {
    return parser.parseCsv(
        String.join("\n", List.of(lines)).getBytes(StandardCharsets.UTF_8), BankProfile.AUTO);
  }
}
