package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Change since the reference date and the value it is measured against, both in base currency. */
record DayMove(BigDecimal change, BigDecimal base) {

  static final DayMove NONE = new DayMove(BigDecimal.ZERO, BigDecimal.ZERO);

  static DayMove unchanged(BigDecimal value) {
    return new DayMove(BigDecimal.ZERO, value);
  }

  static DayMove of(
      Position.Lot lot,
      LocalDate referenceDate,
      BigDecimal unitValue,
      BigDecimal referenceUnitValue) {
    BigDecimal held = lot.remainingQuantity().add(lot.soldQuantityAfter(referenceDate));
    if (held.signum() <= 0) {
      return NONE;
    }
    BigDecimal reference = lot.boughtAfter(referenceDate)
        ? lot.initialCostBase()
        : held.multiply(referenceUnitValue);
    BigDecimal outcome =
        lot.remainingQuantity().multiply(unitValue).add(lot.proceedsAfter(referenceDate));
    return new DayMove(outcome.subtract(reference), reference);
  }

  DayMove plus(DayMove other) {
    return new DayMove(change.add(other.change), base.add(other.base));
  }

  DayMove plusIncome(BigDecimal income) {
    return new DayMove(change.add(income), base);
  }
}
