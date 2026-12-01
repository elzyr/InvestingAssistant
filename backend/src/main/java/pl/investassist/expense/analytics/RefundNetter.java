package pl.investassist.expense.analytics;

import static pl.investassist.expense.analytics.ExpenseAnalyticsEngine.safeLower;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import pl.investassist.expense.classifier.MerchantNormalizer;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

final class RefundNetter {

  private static final Pattern REFUND_WORDS = Pattern.compile(
      "(?<![a-z0-9])(?:zwrot|refund|reversal|korekta|anulowanie)(?![a-z0-9])");
  private static final long REFUND_WINDOW_DAYS = 30L;

  private RefundNetter() {}

  record Netting(
      Map<AnalyticsTransaction, NettedExpense> expenses,
      Map<AnalyticsTransaction, NettedExpense> refundTargets) {}

  static Netting net(Collection<AnalyticsTransaction> transactions) {
    Map<AnalyticsTransaction, NettedExpense> expenses = new LinkedHashMap<>();
    List<AnalyticsTransaction> refunds = new ArrayList<>();
    for (AnalyticsTransaction tx : transactions) {
      if (tx.flowKind() == FlowKind.EXPENSE) {
        BigDecimal amount = tx.baseAmount() != null ? tx.baseAmount().abs() : BigDecimal.ZERO;
        expenses.put(tx, new NettedExpense(tx, amount));
      } else if (tx.flowKind() == FlowKind.REFUND) {
        refunds.add(tx);
      }
    }
    Map<AnalyticsTransaction, NettedExpense> refundTargets = new HashMap<>();
    applyRefundNetting(new ArrayList<>(expenses.values()), refunds, refundTargets);
    return new Netting(expenses, refundTargets);
  }

  private static void applyRefundNetting(
      List<NettedExpense> expenses,
      List<AnalyticsTransaction> refunds,
      Map<AnalyticsTransaction, NettedExpense> refundTargets) {
    if (expenses.isEmpty() || refunds.isEmpty()) {
      return;
    }

    List<AnalyticsTransaction> sortedRefunds = new ArrayList<>(refunds);
    sortedRefunds.sort(Comparator
        .comparing(
            (AnalyticsTransaction r) -> r.baseAmount() != null ? r.baseAmount().abs() : BigDecimal.ZERO,
            Comparator.reverseOrder())
        .thenComparing(AnalyticsTransaction::txDate, Comparator.nullsLast(Comparator.naturalOrder())));

    for (AnalyticsTransaction refund : sortedRefunds) {
      BigDecimal refundAmt = refund.baseAmount() != null ? refund.baseAmount().abs() : BigDecimal.ZERO;
      if (refundAmt.compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }

      NettedExpense bestMatch = findRefundTarget(expenses, refund, refundAmt, true);
      if (bestMatch == null && refund.category() != null && refund.category() != ExpenseCategory.REFUND) {
        bestMatch = findRefundTarget(expenses, refund, refundAmt, false);
      }

      if (bestMatch != null) {
        bestMatch.netAmount = bestMatch.netAmount.subtract(refundAmt).max(BigDecimal.ZERO);
        refundTargets.put(refund, bestMatch);
      }
    }
  }

  private static NettedExpense findRefundTarget(
      List<NettedExpense> expenses,
      AnalyticsTransaction refund,
      BigDecimal refundAmt,
      boolean matchByMerchant) {
    String refundMerchant = refundMatchKey(refund.merchantKey());
    NettedExpense best = null;
    boolean bestExact = false;
    long bestDays = Long.MAX_VALUE;

    for (NettedExpense candidate : expenses) {
      // Several partial refunds may share one purchase
      if (refundAmt.compareTo(candidate.netAmount) > 0) {
        continue;
      }
      if (refund.txDate() != null && candidate.tx.txDate() != null) {
        long days = ChronoUnit.DAYS.between(candidate.tx.txDate(), refund.txDate());
        if (days < 0 || days > REFUND_WINDOW_DAYS) {
          continue;
        }
        boolean matched = matchByMerchant
            ? !refundMerchant.isEmpty()
                && !MerchantNormalizer.isGatewayKey(refundMerchant)
                && refundMerchant.equals(refundMatchKey(candidate.tx.merchantKey()))
            : candidate.tx.category() == refund.category();
        if (matched) {
          boolean exact = refundAmt.compareTo(candidate.netAmount) == 0;
          if (best == null || (exact && !bestExact) || (exact == bestExact && days < bestDays)) {
            best = candidate;
            bestExact = exact;
            bestDays = days;
          }
        }
      }
    }
    return best;
  }

  // "zwrot_sklep" and "sklep" are the same merchant
  private static String refundMatchKey(String merchantKey) {
    String key = safeLower(merchantKey);
    String cleaned = REFUND_WORDS.matcher(key).replaceAll("")
        .replaceAll("_{2,}", "_")
        .replaceAll("^_|_$", "");
    return cleaned.isEmpty() ? key : cleaned;
  }

  static final class NettedExpense {
    final AnalyticsTransaction tx;
    final BigDecimal grossAmount;
    BigDecimal netAmount;

    NettedExpense(AnalyticsTransaction tx, BigDecimal grossAmount) {
      this.tx = tx;
      this.grossAmount = grossAmount;
      this.netAmount = grossAmount;
    }
  }
}
