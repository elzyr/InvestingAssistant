package pl.investassist.expense.analytics;

import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.HUNDRED;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.isFixedCategory;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.safeLower;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.classifier.MerchantNormalizer;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

final class RecurringChargeDetector {

  static final BigDecimal PRICE_HIKE_MIN_PCT = new BigDecimal("5.00");
  private static final BigDecimal RECURRING_TOLERANCE = new BigDecimal("0.12");
  private static final BigDecimal RECURRING_FIXED_TOLERANCE = new BigDecimal("0.35");
  private static final BigDecimal RECURRING_HIKE_TOLERANCE = new BigDecimal("0.25");
  private static final long MIN_CYCLE_DAYS = 20L;
  private static final long CANCELLED_AFTER_DAYS = 45L;

  private RecurringChargeDetector() {}

  static List<RecurringChargeItem> detectRecurringCharges(
      List<AnalyticsTransaction> history,
      Set<String> periodMerchantKeys,
      LocalDate effectiveEnd) {
    if (history.isEmpty() || periodMerchantKeys.isEmpty()) {
      return List.of();
    }

    Map<String, List<AnalyticsTransaction>> byMerchant = new LinkedHashMap<>();
    for (AnalyticsTransaction tx : history) {
      if (tx.flowKind() != FlowKind.EXPENSE || tx.txDate() == null) {
        continue;
      }
      if (effectiveEnd != null && tx.txDate().isAfter(effectiveEnd)) {
        continue;
      }
      String key = safeLower(tx.merchantKey());
      if (key.isEmpty()
          || key.equals("unknown")
          || MerchantNormalizer.isGatewayKey(key)
          || !periodMerchantKeys.contains(key)) {
        continue;
      }
      byMerchant.computeIfAbsent(key, k -> new ArrayList<>()).add(tx);
    }

    List<RecurringChargeItem> recurring = new ArrayList<>();
    for (Map.Entry<String, List<AnalyticsTransaction>> entry : byMerchant.entrySet()) {
      List<AnalyticsTransaction> txs = entry.getValue();
      Map<YearMonth, List<AnalyticsTransaction>> byMonth = new TreeMap<>();
      for (AnalyticsTransaction tx : txs) {
        byMonth.computeIfAbsent(YearMonth.from(tx.txDate()), k -> new ArrayList<>()).add(tx);
      }
      if (byMonth.size() < 2) {
        continue;
      }

      boolean tooFrequentPerMonth = byMonth.values().stream().anyMatch(list -> list.size() > 2);
      if (tooFrequentPerMonth) {
        continue;
      }

      // Group by billing cycle: a 30-day cycle can hit one calendar month twice
      txs.sort(Comparator.comparing(AnalyticsTransaction::txDate));
      List<List<AnalyticsTransaction>> cycles = new ArrayList<>();
      for (AnalyticsTransaction tx : txs) {
        if (cycles.isEmpty() || ChronoUnit.DAYS.between(
            cycles.getLast().getFirst().txDate(), tx.txDate()) >= MIN_CYCLE_DAYS) {
          cycles.add(new ArrayList<>());
        }
        cycles.getLast().add(tx);
      }

      List<MonthlyCharge> monthly = new ArrayList<>(cycles.size());
      for (List<AnalyticsTransaction> monthTxs : cycles) {
        BigDecimal sum = BigDecimal.ZERO;
        for (AnalyticsTransaction t : monthTxs) {
          if (t.baseAmount() != null) {
            sum = sum.add(t.baseAmount().abs());
          }
        }
        AnalyticsTransaction rep = monthTxs.get(monthTxs.size() - 1);
        monthly.add(new MonthlyCharge(rep.txDate(), sum, rep.merchantDisplay(), rep.category()));
      }

      if (!isRecurringSeries(monthly)) {
        continue;
      }
      LocalDate lastCharge = monthly.getLast().date;
      if (effectiveEnd != null
          && ChronoUnit.DAYS.between(lastCharge, effectiveEnd) > CANCELLED_AFTER_DAYS) {
        continue;
      }

      BigDecimal sumAll = BigDecimal.ZERO;
      for (MonthlyCharge mc : monthly) {
        sumAll = sumAll.add(mc.amount);
      }
      BigDecimal avgMonthly = sumAll.divide(BigDecimal.valueOf(monthly.size()), 2, RoundingMode.HALF_UP);
      MonthlyCharge latest = monthly.get(monthly.size() - 1);
      MonthlyCharge prior = monthly.get(monthly.size() - 2);
      BigDecimal annualized = ExpenseSupport.scale2(avgMonthly.multiply(BigDecimal.valueOf(12)));

      BigDecimal priceIncreasePct = null;
      if (prior.amount.compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal deltaPct = latest.amount.subtract(prior.amount)
            .multiply(HUNDRED)
            .divide(prior.amount, 2, RoundingMode.HALF_UP);
        if (deltaPct.compareTo(PRICE_HIKE_MIN_PCT) >= 0) {
          priceIncreasePct = deltaPct;
        }
      }

      recurring.add(new RecurringChargeItem(
          entry.getKey(),
          latest.merchantDisplay,
          latest.category,
          avgMonthly,
          ExpenseSupport.scale2(latest.amount),
          annualized,
          monthly.size(),
          priceIncreasePct,
          latest.date));
    }

    recurring.sort(Comparator.comparing(RecurringChargeItem::annualizedCost).reversed());
    return List.copyOf(recurring);
  }

  private static boolean isRecurringSeries(List<MonthlyCharge> monthly) {
    int n = monthly.size();
    if (n < 2) {
      return false;
    }
    ExpenseCategory latestCat = monthly.get(n - 1).category;
    boolean fixedCategory = isFixedCategory(latestCat);

    int validIntervals = 0;
    int tightAmountPairs = 0;
    int priceSteps = 0;
    int allPairs = n - 1;

    for (int i = 1; i < n; i++) {
      MonthlyCharge prev = monthly.get(i - 1);
      MonthlyCharge curr = monthly.get(i);
      long days = ChronoUnit.DAYS.between(prev.date, curr.date);
      if (days >= 20 && days <= 40) {
        validIntervals++;
      }
      if (prev.amount.compareTo(BigDecimal.ZERO) <= 0) {
        return false;
      }
      BigDecimal relDiff = curr.amount.subtract(prev.amount).abs()
          .divide(prev.amount, 4, RoundingMode.HALF_UP);
      BigDecimal maxAllowed = fixedCategory ? RECURRING_FIXED_TOLERANCE : RECURRING_TOLERANCE;
      if (relDiff.compareTo(maxAllowed) > 0) {
        // One price change per series is a new price, not an irregular amount
        boolean priceStep = n >= 3
            && (i == n - 1 || curr.amount.compareTo(prev.amount) > 0)
            && relDiff.compareTo(RECURRING_HIKE_TOLERANCE) <= 0;
        if (!priceStep || ++priceSteps > 1) {
          return false;
        }
      }
      if (relDiff.compareTo(RECURRING_TOLERANCE) <= 0) {
        tightAmountPairs++;
      }
    }

    if (validIntervals == 0) {
      return false;
    }
    if (!fixedCategory && n >= 3 && tightAmountPairs == 0) {
      return false;
    }
    return validIntervals * 2 >= allPairs;
  }

  private record MonthlyCharge(
      LocalDate date, BigDecimal amount, String merchantDisplay, ExpenseCategory category) {}
}
