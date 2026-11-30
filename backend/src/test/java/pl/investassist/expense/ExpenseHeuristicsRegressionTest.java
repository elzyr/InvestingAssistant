package pl.investassist.expense;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.investassist.expense.analytics.AnalyticsTransaction;
import pl.investassist.expense.analytics.ExpenseAnalyticsEngine;
import pl.investassist.expense.analytics.ExpenseAnalyticsResult;
import pl.investassist.expense.classifier.ClassifiableRow;
import pl.investassist.expense.classifier.ClassifiedTransaction;
import pl.investassist.expense.classifier.ExpenseClassifier;
import pl.investassist.expense.classifier.MerchantNormalizer;
import pl.investassist.expense.classifier.PiiScrubber;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

class ExpenseHeuristicsRegressionTest {

  private final MerchantNormalizer normalizer = new MerchantNormalizer();
  private final PiiScrubber scrubber = new PiiScrubber();
  private final ExpenseClassifier classifier = new ExpenseClassifier(normalizer, scrubber, null);
  private final ExpenseAnalyticsEngine engine = new ExpenseAnalyticsEngine();

  @Test
  void currencyConversionFeeIsAnExpenseAndDividendIsIncome() {
    assertThat(classify("Oplata za przewalutowanie", "-3.50").category())
        .isEqualTo(ExpenseCategory.SERVICES_FEES);
    assertThat(classify("Przewalutowanie EUR PLN", "-500.00").flowKind())
        .isEqualTo(FlowKind.INTERNAL_TRANSFER);
    assertThat(classify("Dywidenda XTB", "120.00").flowKind()).isEqualTo(FlowKind.INCOME);
    assertThat(classify("XTB S.A. wplata", "-120.00").flowKind())
        .isEqualTo(FlowKind.INVESTMENT_SAVING);
  }

  @Test
  void ordinaryWordsDoNotImpersonateBrands() {
    assertThat(normalizer.normalize("Dino Polska 1234").merchantKey()).isEqualTo("dino");
    assertThat(normalizer.normalize("DINO 1234 KRAKOW").merchantKey()).isEqualTo("dino");
    assertThat(normalizer.normalize("Park Dino Rodzinny").merchantKey()).isNotEqualTo("dino");
    assertThat(normalizer.normalize("Restauracja nad Warta").merchantKey()).isNotEqualTo("warta");
    assertThat(normalizer.lookupBrandCategory(normalizer.normalize("House").merchantKey())).isNull();
    assertThat(classify("Rent a car Krakow", "-300.00").category()).isEqualTo(ExpenseCategory.TRAVEL);
  }

  @Test
  void ownerNameInsideCardPurchaseIsNotASelfTransfer() {
    ClassifiedTransaction purchase = classifier.classifyBatchWithMeta(
        List.of(row("Zakup karta Jan Kowalski Rzemioslo", "-80.00")), List.of(), false, "Jan Kowalski")
        .transactions().getFirst();

    assertThat(purchase.flowKind()).isEqualTo(FlowKind.EXPENSE);
  }

  @Test
  void incomingTransferNamingTheOwnerOnceStaysIncomeForReview() {
    ClassifiedTransaction inflow = classifier.classifyBatchWithMeta(
        List.of(row("Przelew przychodzacy ACME SP Z O O Odbiorca Jan Kowalski umowa B2B", "12000.00")),
        List.of(), false, "Jan Kowalski")
        .transactions().getFirst();

    assertThat(inflow.flowKind()).isEqualTo(FlowKind.INCOME);
    assertThat(inflow.needsReview()).isTrue();
  }

  @Test
  void scrubberRemovesCounterpartyNamesAndAddresses() {
    String scrubbed = scrubber.scrub(
        "Przelew Anna Nowak ul. Polna 5/12 00-950 Warszawa za obiad, NOWAK-ZIELINSKA Ewa");

    assertThat(scrubbed)
        .doesNotContain("Anna", "Nowak ul", "Polna", "00-950", "Warszawa")
        .contains("[NAME]", "[ADDRESS]", "za obiad");
    assertThat(scrubber.scrub("Biedronka Market Warszawa")).isEqualTo("Biedronka Market Warszawa");
  }

  @Test
  void ownerNameIsRedactedRegardlessOfDiacriticsAndOrder() {
    assertThat(PiiScrubber.redactName("LUKASZ ZOLC przelew", "Łukasz Żółć", "[OWNER]"))
        .isEqualTo("[OWNER] przelew");
    assertThat(PiiScrubber.redactName("od Żółć Łukasz", "Lukasz Zolc", "[OWNER]"))
        .isEqualTo("od [OWNER]");
  }

  @Test
  void analyticsNetsPrefixedRefundsFromUnknownShops() {
    LocalDate day = LocalDate.of(2026, 3, 5);
    List<AnalyticsTransaction> txs = List.of(
        tx(day, "sklepik_x", "-100.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING),
        tx(day.plusDays(2), "zwrot_sklepik_x", "100.00", FlowKind.REFUND, ExpenseCategory.REFUND));

    assertThat(analyze(txs, day, day.plusDays(20)).kpis().totalExpenses()).isEqualByComparingTo("0");
  }

  @Test
  void thirtyDayCycleWithPriceIncreaseStaysRecurringUntilCancelled() {
    List<AnalyticsTransaction> txs = new ArrayList<>();
    String[] amounts = {"-40.00", "-40.00", "-48.00", "-48.00"};
    LocalDate first = LocalDate.of(2026, 1, 1);
    for (int i = 0; i < amounts.length; i++) {
      // Jan 1, Jan 31, Mar 2, Apr 1: January holds two charges
      txs.add(tx(first.plusDays(30L * i), "streamo", amounts[i], FlowKind.EXPENSE,
          ExpenseCategory.ENTERTAINMENT));
    }

    assertThat(analyze(txs, first, LocalDate.of(2026, 4, 10)).recurringCharges())
        .singleElement()
        .satisfies(charge -> assertThat(charge.latestAmount()).isEqualByComparingTo("48.00"));
    assertThat(analyze(txs, first, LocalDate.of(2026, 7, 31)).recurringCharges()).isEmpty();
  }

  @Test
  void firstRentIsNotAnOutlier() {
    LocalDate day = LocalDate.of(2026, 3, 1);
    List<AnalyticsTransaction> txs = List.of(
        tx(day, "czynsz", "-3000.00", FlowKind.EXPENSE, ExpenseCategory.HOUSING),
        tx(day.plusDays(1), "sklep", "-40.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES),
        tx(day.plusDays(2), "kiosk", "-20.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES));

    assertThat(analyze(txs, day, day.plusDays(30)).outliers()).isEmpty();
  }

  @Test
  void priorAverageCountsMonthsWithoutSpendingInTheCategory() {
    List<AnalyticsTransaction> history = List.of(
        tx(LocalDate.of(2026, 1, 10), "kino", "-300.00", FlowKind.EXPENSE, ExpenseCategory.ENTERTAINMENT),
        tx(LocalDate.of(2026, 2, 10), "sklep", "-50.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES),
        tx(LocalDate.of(2026, 3, 10), "sklep", "-50.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES),
        tx(LocalDate.of(2026, 4, 10), "kino", "-100.00", FlowKind.EXPENSE, ExpenseCategory.ENTERTAINMENT));

    ExpenseAnalyticsResult result = engine.analyze(
        history.subList(3, 4), history, "PLN", LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30));

    assertThat(result.categoryBreakdown().getFirst().previousPeriodAmount())
        .isEqualByComparingTo("100.00");
  }

  private ExpenseAnalyticsResult analyze(
      List<AnalyticsTransaction> txs, LocalDate start, LocalDate end) {
    return engine.analyze(txs, txs, "PLN", start, end);
  }

  private ClassifiedTransaction classify(String description, String amount) {
    return classifier.classifyBatch(List.of(row(description, amount)), List.of(), false).getFirst();
  }

  private static ClassifiableRow row(String description, String amount) {
    return new ClassifiableRow(
        description, LocalDate.of(2026, 3, 1), description, new BigDecimal(amount), "PLN");
  }

  private static AnalyticsTransaction tx(
      LocalDate date, String merchant, String amount, FlowKind flow, ExpenseCategory category) {
    return new AnalyticsTransaction(
        UUID.randomUUID(), date, merchant, merchant, new BigDecimal(amount), flow, category,
        false, false, false);
  }
}
