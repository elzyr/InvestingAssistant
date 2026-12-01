package pl.investassist.expense.analytics;

import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.HUNDRED;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.pct;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.safeLower;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.analytics.RefundNetter.NettedExpense;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

final class ExpenseTrendAndBreakdownCalculator {

  private ExpenseTrendAndBreakdownCalculator() {}

  static Map<ExpenseCategory, BigDecimal> computePriorCategoryMonthlyAvg(
      List<AnalyticsTransaction> history,
      LocalDate periodStart,
      Map<AnalyticsTransaction, NettedExpense> nettedExpenses) {
    if (history.isEmpty() || periodStart == null) {
      return Map.of();
    }
    YearMonth startMonth = YearMonth.from(periodStart);
    List<NettedExpense> priorExpenses = new ArrayList<>();
    Set<YearMonth> priorMonths = new HashSet<>();

    for (AnalyticsTransaction tx : history) {
      if (tx.txDate() == null || tx.baseAmount() == null) {
        continue;
      }
      if (YearMonth.from(tx.txDate()).isBefore(startMonth)) {
        priorMonths.add(YearMonth.from(tx.txDate()));
      }
      if (tx.flowKind() == FlowKind.EXPENSE
          && tx.category() != null
          && YearMonth.from(tx.txDate()).isBefore(startMonth)) {
        priorExpenses.add(nettedExpenses.get(tx));
      }
    }

    if (priorExpenses.isEmpty()) {
      return Map.of();
    }

    Map<ExpenseCategory, Map<YearMonth, BigDecimal>> totalsByCatMonth = new HashMap<>();
    for (NettedExpense ne : priorExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }
      YearMonth ym = YearMonth.from(ne.tx.txDate());
      totalsByCatMonth
          .computeIfAbsent(ne.tx.category(), k -> new HashMap<>())
          .merge(ym, ne.netAmount, BigDecimal::add);
    }

    Map<ExpenseCategory, BigDecimal> avgs = new HashMap<>();
    for (Map.Entry<ExpenseCategory, Map<YearMonth, BigDecimal>> entry : totalsByCatMonth.entrySet()) {
      Map<YearMonth, BigDecimal> monthMap = entry.getValue();
      if (monthMap.isEmpty()) {
        continue;
      }
      BigDecimal sum = BigDecimal.ZERO;
      for (BigDecimal val : monthMap.values()) {
        sum = sum.add(val);
      }
      avgs.put(
          entry.getKey(),
          sum.divide(BigDecimal.valueOf(priorMonths.size()), 2, RoundingMode.HALF_UP));
    }
    return avgs;
  }

  static List<CategoryBreakdownItem> buildCategoryBreakdown(
      List<NettedExpense> periodExpenses,
      BigDecimal totalExpenses,
      Map<ExpenseCategory, BigDecimal> priorMonthlyAvg,
      int periodMonths) {
    Map<ExpenseCategory, BigDecimal> sums = new LinkedHashMap<>();
    Map<ExpenseCategory, Integer> counts = new LinkedHashMap<>();

    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }
      ExpenseCategory cat = ne.tx.category() != null ? ne.tx.category() : ExpenseCategory.OTHER_EXPENSE;
      sums.merge(cat, ne.netAmount, BigDecimal::add);
      counts.merge(cat, 1, Integer::sum);
    }

    BigDecimal monthFactor = BigDecimal.valueOf(Math.max(1, periodMonths));
    List<CategoryBreakdownItem> items = new ArrayList<>(sums.size());
    for (Map.Entry<ExpenseCategory, BigDecimal> entry : sums.entrySet()) {
      ExpenseCategory cat = entry.getKey();
      BigDecimal amt = ExpenseSupport.scale2(entry.getValue());
      BigDecimal share = totalExpenses.compareTo(BigDecimal.ZERO) > 0
          ? pct(amt, totalExpenses)
          : ExpenseSupport.ZERO;
      BigDecimal prevMonthly = priorMonthlyAvg.get(cat);
      BigDecimal scaledPrev = null;
      BigDecimal momPct = null;
      if (prevMonthly != null && prevMonthly.compareTo(BigDecimal.ZERO) > 0) {
        scaledPrev = ExpenseSupport.scale2(prevMonthly.multiply(monthFactor));
        momPct = amt.subtract(scaledPrev).multiply(HUNDRED).divide(scaledPrev, 2, RoundingMode.HALF_UP);
      }
      items.add(new CategoryBreakdownItem(
          cat, amt, share, counts.getOrDefault(cat, 0), scaledPrev, momPct));
    }
    items.sort(Comparator.comparing(CategoryBreakdownItem::amount).reversed());
    return List.copyOf(items);
  }

  static List<MerchantSummaryItem> buildTopMerchants(List<NettedExpense> periodExpenses) {
    Map<String, MerchantAcc> accMap = new LinkedHashMap<>();
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }
      String key = safeLower(ne.tx.merchantKey());
      if (key.isEmpty()) {
        key = "unknown";
      }
      MerchantAcc acc = accMap.computeIfAbsent(
          key, k -> new MerchantAcc(k, ne.tx.merchantDisplay(), ne.tx.category()));
      acc.total = acc.total.add(ne.netAmount);
      acc.count++;
    }

    return accMap.values().stream()
        .sorted(Comparator.comparing((MerchantAcc a) -> a.total).reversed())
        .limit(10)
        .map(a -> new MerchantSummaryItem(
            a.key,
            a.display,
            a.category,
            ExpenseSupport.scale2(a.total),
            a.count,
            a.total.divide(BigDecimal.valueOf(a.count), 2, RoundingMode.HALF_UP)))
        .toList();
  }

  static List<MonthlyTrendPoint> buildMonthlyTrend(
      List<AnalyticsTransaction> history,
      Map<AnalyticsTransaction, NettedExpense> nettedExpenses) {
    if (history.isEmpty()) {
      return List.of();
    }
    Map<YearMonth, MonthAcc> byMonth = new TreeMap<>();
    List<NettedExpense> allExpenses = new ArrayList<>();

    for (AnalyticsTransaction tx : history) {
      if (tx.txDate() == null) {
        continue;
      }
      MonthAcc acc = byMonth.computeIfAbsent(YearMonth.from(tx.txDate()), k -> new MonthAcc());
      acc.transactionCount++;
      BigDecimal signed = tx.baseAmount() != null ? tx.baseAmount() : BigDecimal.ZERO;
      BigDecimal abs = signed.abs();
      if (tx.flowKind() != null) {
        switch (tx.flowKind()) {
          case INCOME -> acc.income = acc.income.add(abs);
          case INVESTMENT_SAVING -> acc.netInvestments = acc.netInvestments.add(signed.negate());
          case EXPENSE -> allExpenses.add(nettedExpenses.get(tx));
          case INTERNAL_TRANSFER, REFUND -> {}
        }
      }
    }

    for (NettedExpense ne : allExpenses) {
      MonthAcc acc = byMonth.get(YearMonth.from(ne.tx.txDate()));
      if (acc != null) {
        acc.expenses = acc.expenses.add(ne.netAmount);
        if (ne.netAmount.compareTo(BigDecimal.ZERO) > 0) {
          ExpenseCategory cat =
              ne.tx.category() != null ? ne.tx.category() : ExpenseCategory.OTHER_EXPENSE;
          acc.expensesByCategory.merge(cat, ne.netAmount, BigDecimal::add);
        }
      }
    }

    List<MonthlyTrendPoint> points = new ArrayList<>(byMonth.size());
    for (Map.Entry<YearMonth, MonthAcc> entry : byMonth.entrySet()) {
      YearMonth ym = entry.getKey();
      MonthAcc acc = entry.getValue();
      BigDecimal scaledIncome = ExpenseSupport.scale2(acc.income);
      BigDecimal scaledExpenses = ExpenseSupport.scale2(acc.expenses);
      BigDecimal scaledInvestments = ExpenseSupport.scale2(acc.netInvestments.max(BigDecimal.ZERO));
      BigDecimal scaledNet = ExpenseSupport.scale2(acc.income.subtract(acc.expenses));

      ExpenseCategory topCategory = null;
      BigDecimal bestAmount = BigDecimal.ZERO;
      for (Map.Entry<ExpenseCategory, BigDecimal> catEntry : acc.expensesByCategory.entrySet()) {
        if (catEntry.getValue().compareTo(bestAmount) > 0) {
          topCategory = catEntry.getKey();
          bestAmount = catEntry.getValue();
        }
      }
      BigDecimal topCategoryAmount =
          topCategory != null ? ExpenseSupport.scale2(bestAmount) : ExpenseSupport.ZERO;

      BigDecimal savingsRatePct =
          scaledIncome.compareTo(BigDecimal.ZERO) > 0 ? pct(scaledNet, scaledIncome) : null;

      MonthAcc prevMonth = byMonth.get(ym.minusMonths(1));
      BigDecimal momExpensesChangePct = null;
      if (prevMonth != null) {
        BigDecimal prevExpenses = ExpenseSupport.scale2(prevMonth.expenses);
        if (prevExpenses.compareTo(BigDecimal.ZERO) > 0) {
          momExpensesChangePct = pct(scaledExpenses.subtract(prevExpenses), prevExpenses);
        }
      }

      points.add(new MonthlyTrendPoint(
          ym.toString(),
          scaledIncome,
          scaledExpenses,
          scaledInvestments,
          scaledNet,
          acc.transactionCount,
          topCategory,
          topCategoryAmount,
          savingsRatePct,
          momExpensesChangePct));
    }
    return List.copyOf(points);
  }

  static final class MerchantAcc {
    final String key;
    final String display;
    final ExpenseCategory category;
    BigDecimal total = BigDecimal.ZERO;
    int count = 0;

    MerchantAcc(String key, String display, ExpenseCategory category) {
      this.key = key;
      this.display = display;
      this.category = category;
    }
  }

  private static final class MonthAcc {
    BigDecimal income = BigDecimal.ZERO;
    BigDecimal expenses = BigDecimal.ZERO;
    BigDecimal netInvestments = BigDecimal.ZERO;
    int transactionCount = 0;
    final Map<ExpenseCategory, BigDecimal> expensesByCategory = new EnumMap<>(ExpenseCategory.class);
  }
}
