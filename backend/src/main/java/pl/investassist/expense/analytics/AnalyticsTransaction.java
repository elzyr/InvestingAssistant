package pl.investassist.expense.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

public record AnalyticsTransaction(
    UUID id,
    LocalDate txDate,
    String merchantKey,
    String merchantDisplay,
    BigDecimal baseAmount,
    FlowKind flowKind,
    ExpenseCategory category,
    boolean excluded,
    boolean fxDegraded,
    boolean needsReview) {

  // Without an id two equal-looking rows are still distinct transactions
  @Override
  public boolean equals(Object other) {
    if (id == null) {
      return this == other;
    }
    return other instanceof AnalyticsTransaction o
        && id.equals(o.id)
        && Objects.equals(txDate, o.txDate)
        && Objects.equals(merchantKey, o.merchantKey)
        && Objects.equals(merchantDisplay, o.merchantDisplay)
        && Objects.equals(baseAmount, o.baseAmount)
        && flowKind == o.flowKind
        && category == o.category
        && excluded == o.excluded
        && fxDegraded == o.fxDegraded
        && needsReview == o.needsReview;
  }

  @Override
  public int hashCode() {
    return id == null
        ? System.identityHashCode(this)
        : Objects.hash(id, txDate, merchantKey, baseAmount, flowKind, category);
  }
}
