package pl.investassist.expense.analytics;

import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.isFixedCategory;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.pct;
import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.safeLower;
import static pl.investassist.expense.analytics.RecurringChargeDetector.PRICE_HIKE_MIN_PCT;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.analytics.ExpenseTrendAndBreakdownCalculator.MerchantAcc;
import pl.investassist.expense.analytics.RefundNetter.NettedExpense;

final class ExpenseInsightGenerator {

  private static final BigDecimal SMALL_PURCHASE_LIMIT = new BigDecimal("50.00");
  private static final int SMALL_PURCHASE_MIN_COUNT = 5;
  private static final BigDecimal MOM_SPIKE_MIN_PCT = new BigDecimal("20.00");
  private static final BigDecimal MOM_SPIKE_MIN_DELTA = new BigDecimal("100.00");

  private ExpenseInsightGenerator() {}

  static List<ExpenseInsightDto> buildInsights(
      String currency,
      ExpenseKpis kpis,
      List<NettedExpense> periodExpenses,
      List<CategoryBreakdownItem> breakdown,
      List<RecurringChargeItem> recurring,
      List<OutlierExpenseItem> outliers,
      int periodMonths) {

    List<ExpenseInsightDto> insights = new ArrayList<>();
    BigDecimal monthDivisor = BigDecimal.valueOf(Math.max(1, periodMonths));

    for (RecurringChargeItem rec : recurring) {
      if (rec.priceIncreasePct() != null && rec.priceIncreasePct().compareTo(PRICE_HIKE_MIN_PCT) >= 0) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("merchant", rec.merchantDisplay());
        params.put("pct", rec.priceIncreasePct());
        params.put("amount", rec.latestAmount());
        params.put("annualized", rec.annualizedCost());
        params.put("currency", currency);
        insights.add(new ExpenseInsightDto("RECURRING_PRICE_HIKE", "WARN", Map.copyOf(params)));
      }
    }

    for (CategoryBreakdownItem item : breakdown) {
      if (item.previousPeriodAmount() != null && item.momChangePct() != null) {
        BigDecimal monthlyDelta = item.amount().subtract(item.previousPeriodAmount())
            .divide(monthDivisor, 2, RoundingMode.HALF_UP);
        if (monthlyDelta.compareTo(MOM_SPIKE_MIN_DELTA) >= 0
            && item.momChangePct().compareTo(MOM_SPIKE_MIN_PCT) >= 0) {
          Map<String, Object> params = new LinkedHashMap<>();
          params.put("category", item.category().name());
          params.put("pct", item.momChangePct());
          params.put("amount", item.amount());
          params.put("previous", item.previousPeriodAmount());
          params.put("currency", currency);
          insights.add(new ExpenseInsightDto("CATEGORY_MOM_SPIKE", "WARN", Map.copyOf(params)));
        }
      }
    }

    Map<String, MerchantAcc> smallByMerchant = new LinkedHashMap<>();
    int totalSmallCount = 0;
    BigDecimal totalSmallSum = BigDecimal.ZERO;
    for (NettedExpense ne : periodExpenses) {
      if (ne.netAmount.compareTo(BigDecimal.ZERO) <= 0
          || ne.netAmount.compareTo(SMALL_PURCHASE_LIMIT) > 0
          || isFixedCategory(ne.tx.category())) {
        continue;
      }
      totalSmallCount++;
      totalSmallSum = totalSmallSum.add(ne.netAmount);
      String key = safeLower(ne.tx.merchantKey());
      MerchantAcc acc = smallByMerchant.computeIfAbsent(
          key, k -> new MerchantAcc(k, ne.tx.merchantDisplay(), ne.tx.category()));
      acc.count++;
      acc.total = acc.total.add(ne.netAmount);
    }

    MerchantAcc topSmallMerchant = smallByMerchant.values().stream()
        .filter(a -> a.count >= SMALL_PURCHASE_MIN_COUNT)
        .max(Comparator.comparing((MerchantAcc a) -> a.total))
        .orElse(null);

    if (topSmallMerchant != null) {
      Map<String, Object> params = new LinkedHashMap<>();
      params.put("merchant", topSmallMerchant.display);
      params.put("count", topSmallMerchant.count);
      params.put("total", ExpenseSupport.scale2(topSmallMerchant.total));
      params.put("currency", currency);
      insights.add(new ExpenseInsightDto("CONVENIENCE_DRAIN", "WARN", Map.copyOf(params)));
    } else if (totalSmallCount >= SMALL_PURCHASE_MIN_COUNT) {
      Map<String, Object> params = new LinkedHashMap<>();
      params.put("merchant", "");
      params.put("count", totalSmallCount);
      params.put("total", ExpenseSupport.scale2(totalSmallSum));
      params.put("currency", currency);
      insights.add(new ExpenseInsightDto("CONVENIENCE_DRAIN", "WARN", Map.copyOf(params)));
    }

    if (!outliers.isEmpty()) {
      Map<String, Object> params = new LinkedHashMap<>();
      params.put("count", outliers.size());
      params.put("total", kpis.oneOffOutliersTotal());
      params.put("baseLiving", kpis.baseLivingExpenses());
      params.put("currency", currency);
      insights.add(new ExpenseInsightDto("ONE_OFF_OUTLIERS", "INFO", Map.copyOf(params)));
    }

    if (kpis.fixedSharePct().compareTo(new BigDecimal("60.00")) >= 0) {
      Map<String, Object> params = new LinkedHashMap<>();
      params.put("pct", kpis.fixedSharePct());
      insights.add(new ExpenseInsightDto("HIGH_FIXED_COSTS", "WARN", Map.copyOf(params)));
    }

    if (kpis.savingsRatePct() != null) {
      if (kpis.savingsRatePct().compareTo(new BigDecimal("20.00")) >= 0) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pct", kpis.savingsRatePct());
        params.put("netCashflow", kpis.netCashflow());
        params.put("currency", currency);
        insights.add(new ExpenseInsightDto("HEALTHY_SAVINGS_RATE", "SUCCESS", Map.copyOf(params)));
      } else if (kpis.savingsRatePct().compareTo(new BigDecimal("10.00")) < 0) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pct", kpis.savingsRatePct());
        insights.add(new ExpenseInsightDto("LOW_SAVINGS_RATE", "WARN", Map.copyOf(params)));
      }
    }

    if (kpis.fxDegradedCount() > 0) {
      insights.add(new ExpenseInsightDto(
          "FX_DEGRADED_WARNING", "WARN", Map.of("count", kpis.fxDegradedCount())));
    }

    if (kpis.needsReviewCount() > 0) {
      insights.add(new ExpenseInsightDto(
          "NEEDS_REVIEW_ITEMS", "INFO", Map.of("count", kpis.needsReviewCount())));
    }

    return List.copyOf(insights);
  }
}
