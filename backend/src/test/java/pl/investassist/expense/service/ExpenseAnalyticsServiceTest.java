package pl.investassist.expense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.investassist.expense.dto.response.ExpenseAnalyticsResponse;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.entity.ExpenseStatement;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

class ExpenseAnalyticsServiceTest extends ExpenseServiceTestSupport {

  @Test
  void getAnalytics_includesMatchingRefundsWhenFilteringByExpenseCategory() {
    stubUserPln();
    LocalDate from = LocalDate.of(2026, 10, 1);
    LocalDate to = LocalDate.of(2026, 10, 31);
    ExpenseTransaction shopping = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 2), "zalando", "Zalando", null,
        "-450.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    ExpenseTransaction refund = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 6), "zalando", "Zalando Zwrot", null,
        "450.00", FlowKind.REFUND, ExpenseCategory.REFUND);

    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(refund, shopping));

    ExpenseAnalyticsResponse response = analyticsService.getAnalytics(
        userId, from, to, null, ExpenseCategory.SHOPPING, true, "en");

    assertThat(response.kpis().totalExpenses()).isEqualByComparingTo("0.00");
    assertThat(response.kpis().totalRefundsNetted()).isEqualByComparingTo("450.00");
    assertThat(response.transactions()).hasSize(1);
    assertThat(response.transactions().get(0).category()).isEqualTo(ExpenseCategory.SHOPPING);
  }

  @Test
  void getAnalytics_filtersByStatementIdAndDateRangeAndSupportsOmittingTransactions() {
    stubUserPln();
    llmPort.enabled = true;

    UUID stmtA = UUID.randomUUID();
    UUID stmtB = UUID.randomUUID();
    LocalDate from = LocalDate.of(2026, 10, 1);
    LocalDate to = LocalDate.of(2026, 10, 31);

    ExpenseStatement statementA = new ExpenseStatement();
    statementA.setId(stmtA);
    when(statementRepository.findByIdAndUserId(stmtA, userId)).thenReturn(Optional.of(statementA));

    ExpenseTransaction inRangeStmtA = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 10), "biedronka", "Biedronka", null,
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES);
    inRangeStmtA.setStatementId(stmtA);
    inRangeStmtA.setRawDescription("PLATNOSC KARTA BIEDRONKA PL61 1090 1014 0000 0712 1981 2874");

    ExpenseTransaction incomeStmtA = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 2), "pracodawca", "Wynagrodzenie", null,
        "5000.00", FlowKind.INCOME, ExpenseCategory.INCOME);
    incomeStmtA.setStatementId(stmtA);

    ExpenseTransaction beforeFromStmtA = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 9, 25), "lidl", "Lidl", null,
        "-150.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES);
    beforeFromStmtA.setStatementId(stmtA);

    ExpenseTransaction afterToStmtA = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 11, 2), "zabka", "Żabka", null,
        "-40.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES);
    afterToStmtA.setStatementId(stmtA);

    ExpenseTransaction inRangeStmtB = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 15), "allegro", "Allegro", null,
        "-999.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    inRangeStmtB.setStatementId(stmtB);

    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(afterToStmtA, inRangeStmtB, inRangeStmtA, incomeStmtA, beforeFromStmtA));

    ExpenseAnalyticsResponse response = analyticsService.getAnalytics(
        userId, from, to, stmtA, null, true, "pl");

    assertThat(response.transactions()).hasSize(2);
    assertThat(response.transactions())
        .extracting(ExpenseTransactionResponse::id)
        .containsExactlyInAnyOrder(inRangeStmtA.getId(), incomeStmtA.getId());
    assertThat(response.kpis().totalIncome()).isEqualByComparingTo("5000.00");
    assertThat(response.kpis().totalExpenses()).isEqualByComparingTo("200.00");

    ExpenseAnalyticsResponse summaryOnly = analyticsService.getAnalytics(
        userId, from, to, stmtA, null, false, "pl");
    assertThat(summaryOnly.transactions()).isEmpty();
    assertThat(summaryOnly.kpis().totalExpenses()).isEqualByComparingTo("200.00");
    assertThat(summaryOnly.monthlyTrend()).isNotEmpty();
  }

  @Test
  void getAnalytics_scopesGatewayTransactionsByPhraseKeySoUnrelatedBlikPaymentsDoNotMerge() {
    stubUserPln();
    LocalDate from = LocalDate.of(2026, 10, 1);
    LocalDate to = LocalDate.of(2026, 10, 31);

    ExpenseTransaction augFlowers = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 8, 10), "blik", "Kwiaciarnia", "kwiaciarnia",
        "-100.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    ExpenseTransaction sepPharmacy = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 9, 11), "blik", "Apteka Xyz", "apteka xyz",
        "-105.00", FlowKind.EXPENSE, ExpenseCategory.HEALTH);
    ExpenseTransaction octBarber = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 10), "blik", "Fryzjer", "fryzjer",
        "-100.00", FlowKind.EXPENSE, ExpenseCategory.SERVICES_FEES);
    ExpenseTransaction octDentist = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 12), "blik", "Dentystyka", "dentystyka",
        "-1800.00", FlowKind.EXPENSE, ExpenseCategory.HEALTH);

    ExpenseTransaction augCourse = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 8, 5), "payu", "Kurs Angielskiego", "kurs angielskiego",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.EDUCATION);
    ExpenseTransaction sepCourse = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 9, 5), "payu", "Kurs Angielskiego", "kurs angielskiego",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.EDUCATION);
    ExpenseTransaction octCourse = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 5), "payu", "Kurs Angielskiego", "kurs angielskiego",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.EDUCATION);

    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(octDentist, octBarber, octCourse, sepPharmacy, sepCourse, augFlowers, augCourse));

    ExpenseAnalyticsResponse response = analyticsService.getAnalytics(
        userId, from, to, null, null, true, "en");

    assertThat(response.recurringCharges()).hasSize(1);
    assertThat(response.recurringCharges().get(0).merchantKey()).isEqualTo("payu:kurs angielskiego");
    assertThat(response.recurringCharges().get(0).merchantDisplay()).isEqualTo("Kurs Angielskiego");

    assertThat(response.outliers()).hasSize(1);
    assertThat(response.outliers().get(0).merchantDisplay()).isEqualTo("Dentystyka");
    assertThat(response.outliers().get(0).amount()).isEqualByComparingTo("1800.00");
    assertThat(response.kpis().oneOffOutliersTotal()).isEqualByComparingTo("1800.00");
    assertThat(response.kpis().baseLivingExpenses()).isEqualByComparingTo("300.00");
    assertThat(response.kpis().fixedCostsTotal()).isEqualByComparingTo("200.00");

    assertThat(response.topMerchants())
        .extracting(m -> m.merchantKey())
        .containsExactly("blik:dentystyka", "payu:kurs angielskiego", "blik:fryzjer");

    Map<UUID, Boolean> recurringById = response.transactions().stream()
        .collect(java.util.stream.Collectors.toMap(ExpenseTransactionResponse::id, ExpenseTransactionResponse::isRecurring));
    assertThat(recurringById.get(octCourse.getId())).isTrue();
    assertThat(recurringById.get(octBarber.getId())).isFalse();
    assertThat(recurringById.get(octDentist.getId())).isFalse();
  }
}
