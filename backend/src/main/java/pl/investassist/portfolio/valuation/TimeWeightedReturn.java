package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class TimeWeightedReturn {

  private record Period(double startValue, double endValue, double netCashFlow) {}

  private final List<Period> periods = new ArrayList<>();
  private BigDecimal previousValue = BigDecimal.ZERO;
  private BigDecimal previousExternalFlow = BigDecimal.ZERO;
  private BigDecimal previousSettledTax = BigDecimal.ZERO;

  void reset(BigDecimal value, BigDecimal externalFlow, BigDecimal settledTax) {
    previousValue = value;
    previousExternalFlow = externalFlow;
    previousSettledTax = settledTax;
  }

  void record(BigDecimal value, BigDecimal externalFlow, BigDecimal settledTax) {
    BigDecimal netFlow = externalFlow
        .subtract(previousExternalFlow)
        .add(settledTax.subtract(previousSettledTax));
    periods.add(new Period(previousValue.doubleValue(), value.doubleValue(), netFlow.doubleValue()));
    reset(value, externalFlow, settledTax);
  }

  BigDecimal percent() {
    return Rounding.fromDouble(compound() * 100.0, 2);
  }

  double compound() {
    double product = 1.0;
    boolean hasValidPeriod = false;
    for (Period period : periods) {
      double base = period.startValue() + Math.max(0.0, period.netCashFlow());
      if (base <= 0.0) {
        continue;
      }
      double subReturn = (period.endValue() - Math.min(0.0, period.netCashFlow())) / base;
      if (Double.isFinite(subReturn)) {
        product *= Math.max(0.0, subReturn);
        hasValidPeriod = true;
      }
    }
    if (!hasValidPeriod) {
      return 0.0;
    }
    double result = product - 1.0;
    return Math.abs(result) < 1e-12 ? 0.0 : result;
  }
}
