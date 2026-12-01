package pl.investassist.expense.analytics;

import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.isFixedCategory;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.safeLower;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.analytics.RefundNetter.NettedExpense;

final class OutlierExpenseDetector {

  private static final BigDecimal OUTLIER_MIN_FLOOR = new BigDecimal("500.00");
  private static final BigDecimal OUTLIER_MEDIAN_MULTIPLIER = new BigDecimal("2.5");

  private OutlierExpenseDetector() {}

  static List<OutlierExpenseItem> detectOutliers(
      List<NettedExpense> periodExpenses, Set<String> recurringKeys) {
    List<BigDecimal> positiveAmounts = new ArrayList<>();
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) > 0) {
        positiveAmounts.add(ne.netAmount);
      }
    }
    if (positiveAmounts.isEmpty()) {
      return List.of();
    }

    positiveAmounts.sort(Comparator.naturalOrder());
    BigDecimal median = computeMedian(positiveAmounts);
    BigDecimal threshold = OUTLIER_MIN_FLOOR.max(median.multiply(OUTLIER_MEDIAN_MULTIPLIER));

    List<OutlierExpenseItem> outliers = new ArrayList<>();
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(threshold) < 0) {
        continue;
      }
      String key = safeLower(ne.tx.merchantKey());
      // Rent and bills are expected even before enough history marks them recurring
      if (recurringKeys.contains(key) || isFixedCategory(ne.tx.category())) {
        continue;
      }
      outliers.add(new OutlierExpenseItem(
          ne.tx.id(),
          ne.tx.txDate(),
          ne.tx.merchantKey(),
          ne.tx.merchantDisplay(),
          ne.tx.category(),
          ExpenseSupport.scale2(ne.netAmount)));
    }
    outliers.sort(Comparator.comparing(OutlierExpenseItem::amount).reversed());
    return List.copyOf(outliers);
  }

  private static BigDecimal computeMedian(List<BigDecimal> sorted) {
    int n = sorted.size();
    if (n % 2 == 1) {
      return sorted.get(n / 2);
    }
    return sorted.get((n / 2) - 1)
        .add(sorted.get(n / 2))
        .divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
  }
}
