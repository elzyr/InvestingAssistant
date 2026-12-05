package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Rounding {

  public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private Rounding() {}

  static BigDecimal scale(BigDecimal value, int scale) {
    return value.setScale(scale, RoundingMode.HALF_UP);
  }

  static BigDecimal fromDouble(double value, int scale) {
    if (!Double.isFinite(value)) {
      return BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP);
    }
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
  }

  static BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
    return percent(numerator, denominator, 2);
  }

  static BigDecimal percent(BigDecimal numerator, BigDecimal denominator, int scale) {
    if (denominator.signum() <= 0) {
      return BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP);
    }
    return numerator.multiply(HUNDRED).divide(denominator, scale, RoundingMode.HALF_UP);
  }

  static BigDecimal ratioToPercent(Double ratio) {
    if (ratio == null || !Double.isFinite(ratio)) {
      return null;
    }
    return fromDouble(ratio * 100.0, 2);
  }
}
