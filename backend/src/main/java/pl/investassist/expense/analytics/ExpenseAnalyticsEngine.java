package pl.investassist.expense.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.analytics.RefundNetter.NettedExpense;
import pl.investassist.expense.enums.ExpenseCategory;

@Component
public class ExpenseAnalyticsEngine {

  static final BigDecimal HUNDRED = new BigDecimal("100");

  public ExpenseAnalyticsResult analyze(
      List<AnalyticsTransaction> periodTransactions,
      List<AnalyticsTransaction> allHistoryTransactions,
      String baseCurrency,
      LocalDate periodStart,
      LocalDate periodEnd) {

    String currency = baseCurrency != null && !baseCurrency.isBlank() ? baseCurrency : "PLN";
    List<AnalyticsTransaction> allActivePeriod = filterActive(periodTransactions);
    List<AnalyticsTransaction> activePeriod = withBaseAmount(allActivePeriod);
    List<AnalyticsTransaction> activeHistory =
        allHistoryTransactions != null && !allHistoryTransactions.isEmpty()
            ? withBaseAmount(filterActive(allHistoryTransactions))
            : activePeriod;

    int needsReviewCount = 0;
    int fxDegradedCount = 0;
    BigDecimal totalIncome = BigDecimal.ZERO;
    BigDecimal netInvestmentsSavings = BigDecimal.ZERO;
    BigDecimal totalInternalTransfers = BigDecimal.ZERO;

    Set<AnalyticsTransaction> known = new LinkedHashSet<>(activeHistory);
    known.addAll(activePeriod);
    RefundNetter.Netting netting = RefundNetter.net(known);

    List<NettedExpense> periodExpenses = new ArrayList<>();

    for (AnalyticsTransaction tx : allActivePeriod) {
      if (tx.needsReview()) {
        needsReviewCount++;
      }
      if (tx.fxDegraded()) {
        fxDegradedCount++;
      }
    }

    for (AnalyticsTransaction tx : activePeriod) {
      BigDecimal signedAmount = tx.baseAmount() != null ? tx.baseAmount() : BigDecimal.ZERO;
      BigDecimal absAmount = signedAmount.abs();
      switch (tx.flowKind()) {
        case INCOME -> totalIncome = totalIncome.add(absAmount);
        case INVESTMENT_SAVING -> netInvestmentsSavings = netInvestmentsSavings.add(signedAmount.negate());
        case INTERNAL_TRANSFER -> totalInternalTransfers = totalInternalTransfers.add(absAmount);
        case EXPENSE -> periodExpenses.add(netting.expenses().get(tx));
        case REFUND -> {}
      }
    }

    BigDecimal totalInvestmentsSavings = netInvestmentsSavings.max(BigDecimal.ZERO);
    Set<AnalyticsTransaction> pairedPeriodRefunds = new HashSet<>();
    Set<NettedExpense> periodTargets = new HashSet<>(periodExpenses);
    netting.refundTargets().forEach((refund, target) -> {
      if (periodTargets.contains(target)) {
        pairedPeriodRefunds.add(refund);
      }
    });
    BigDecimal totalRefundsNetted = BigDecimal.ZERO;
    for (AnalyticsTransaction refund : pairedPeriodRefunds) {
      totalRefundsNetted = totalRefundsNetted.add(refund.baseAmount().abs());
    }

    BigDecimal totalExpenses = BigDecimal.ZERO;
    for (NettedExpense ne : periodExpenses) {
      totalExpenses = totalExpenses.add(ne.netAmount);
    }

    LocalDate effectiveStart = resolveStart(periodStart, allActivePeriod);
    LocalDate effectiveEnd = resolveEnd(periodEnd, allActivePeriod);
    int periodMonths = countPeriodMonths(effectiveStart, effectiveEnd);

    Set<String> periodMerchantKeys = new HashSet<>();
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) > 0
          && ne.tx.merchantKey() != null
          && !ne.tx.merchantKey().isBlank()) {
        periodMerchantKeys.add(ne.tx.merchantKey().toLowerCase(Locale.ROOT));
      }
    }

    List<RecurringChargeItem> recurringCharges =
        RecurringChargeDetector.detectRecurringCharges(activeHistory, periodMerchantKeys, effectiveEnd);
    Set<String> recurringKeys = new HashSet<>();
    for (RecurringChargeItem item : recurringCharges) {
      recurringKeys.add(item.merchantKey().toLowerCase(Locale.ROOT));
    }

    BigDecimal fixedCostsTotal = BigDecimal.ZERO;
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }
      String key = safeLower(ne.tx.merchantKey());
      boolean isFixed = recurringKeys.contains(key) || isFixedCategory(ne.tx.category());
      if (isFixed) {
        fixedCostsTotal = fixedCostsTotal.add(ne.netAmount);
      }
    }
    BigDecimal variableCostsTotal = totalExpenses.subtract(fixedCostsTotal).max(BigDecimal.ZERO);
    BigDecimal fixedSharePct = totalExpenses.compareTo(BigDecimal.ZERO) > 0
        ? pct(fixedCostsTotal, totalExpenses)
        : ExpenseSupport.ZERO;

    List<OutlierExpenseItem> outliers = OutlierExpenseDetector.detectOutliers(periodExpenses, recurringKeys);
    BigDecimal oneOffOutliersTotal = BigDecimal.ZERO;
    for (OutlierExpenseItem o : outliers) {
      oneOffOutliersTotal = oneOffOutliersTotal.add(o.amount());
    }
    BigDecimal baseLivingExpenses = totalExpenses.subtract(oneOffOutliersTotal).max(BigDecimal.ZERO);

    BigDecimal netCashflow = totalIncome.subtract(totalExpenses);
    BigDecimal savingsRatePct = totalIncome.compareTo(BigDecimal.ZERO) > 0
        ? pct(netCashflow, totalIncome)
        : null;

    Map<ExpenseCategory, BigDecimal> priorCategoryMonthlyAvg =
        ExpenseTrendAndBreakdownCalculator.computePriorCategoryMonthlyAvg(
            activeHistory, effectiveStart, netting.expenses());

    List<CategoryBreakdownItem> categoryBreakdown =
        ExpenseTrendAndBreakdownCalculator.buildCategoryBreakdown(periodExpenses, totalExpenses, priorCategoryMonthlyAvg, periodMonths);
    List<MerchantSummaryItem> topMerchants = ExpenseTrendAndBreakdownCalculator.buildTopMerchants(periodExpenses);
    List<MonthlyTrendPoint> monthlyTrend = ExpenseTrendAndBreakdownCalculator.buildMonthlyTrend(activeHistory, netting.expenses());

    ExpenseKpis kpis = new ExpenseKpis(
        ExpenseSupport.scale2(totalIncome),
        ExpenseSupport.scale2(totalExpenses),
        ExpenseSupport.scale2(baseLivingExpenses),
        ExpenseSupport.scale2(oneOffOutliersTotal),
        ExpenseSupport.scale2(totalInvestmentsSavings),
        ExpenseSupport.scale2(totalInternalTransfers),
        ExpenseSupport.scale2(totalRefundsNetted),
        ExpenseSupport.scale2(netCashflow),
        savingsRatePct,
        ExpenseSupport.scale2(fixedCostsTotal),
        ExpenseSupport.scale2(variableCostsTotal),
        fixedSharePct,
        needsReviewCount,
        fxDegradedCount);

    List<ExpenseInsightDto> insights = ExpenseInsightGenerator.buildInsights(
        currency,
        kpis,
        periodExpenses,
        categoryBreakdown,
        recurringCharges,
        outliers,
        periodMonths);

    return new ExpenseAnalyticsResult(
        currency,
        effectiveStart,
        effectiveEnd,
        kpis,
        categoryBreakdown,
        topMerchants,
        monthlyTrend,
        recurringCharges,
        outliers,
        insights);
  }

  private static List<AnalyticsTransaction> filterActive(List<AnalyticsTransaction> input) {
    if (input == null || input.isEmpty()) {
      return List.of();
    }
    List<AnalyticsTransaction> out = new ArrayList<>(input.size());
    for (AnalyticsTransaction tx : input) {
      if (tx != null && !tx.excluded()) {
        out.add(tx);
      }
    }
    return out;
  }

  // Without an exchange rate the base amount is still in the foreign currency
  private static List<AnalyticsTransaction> withBaseAmount(List<AnalyticsTransaction> input) {
    return input.stream().filter(tx -> !tx.fxDegraded()).toList();
  }

  private static LocalDate resolveStart(LocalDate explicit, List<AnalyticsTransaction> txs) {
    if (explicit != null) {
      return explicit;
    }
    return txs.stream()
        .map(AnalyticsTransaction::txDate)
        .filter(d -> d != null)
        .min(Comparator.naturalOrder())
        .orElse(null);
  }

  private static LocalDate resolveEnd(LocalDate explicit, List<AnalyticsTransaction> txs) {
    if (explicit != null) {
      return explicit;
    }
    return txs.stream()
        .map(AnalyticsTransaction::txDate)
        .filter(d -> d != null)
        .max(Comparator.naturalOrder())
        .orElse(null);
  }

  private static int countPeriodMonths(LocalDate start, LocalDate end) {
    if (start == null || end == null || end.isBefore(start)) {
      return 1;
    }
    long months = ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(end)) + 1;
    return (int) Math.max(1L, months);
  }

  static BigDecimal pct(BigDecimal part, BigDecimal whole) {
    return part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
  }

  static boolean isFixedCategory(ExpenseCategory category) {
    return category == ExpenseCategory.HOUSING
        || category == ExpenseCategory.UTILITIES
        || category == ExpenseCategory.TELECOM
        || category == ExpenseCategory.SUBSCRIPTIONS;
  }

  static String safeLower(String s) {
    return s != null ? s.trim().toLowerCase(Locale.ROOT) : "";
  }
}
