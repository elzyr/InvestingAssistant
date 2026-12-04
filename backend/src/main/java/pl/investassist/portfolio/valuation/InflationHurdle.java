package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

final class InflationHurdle {

  private static final int MAX_CPI_LAG_MONTHS = 2;
  private static final double MS_PER_YEAR = 365.0 * Xirr.MS_PER_DAY;

  record CostLot(double cost, LocalDateTime executedAt) {}

  record RealReturn(double realProfitAmount, Double realProfitPercent, Double realXirr) {}

  private InflationHurdle() {}

  static RealReturn realReturn(
      Double hurdle, double portfolioValue, Double cpiPercent, Double nominalXirr) {
    if (hurdle == null) {
      return null;
    }
    double realProfitAmount = portfolioValue - hurdle;
    Double realProfitPercent = hurdle > 0.0 ? (realProfitAmount / hurdle) * 100.0 : null;
    Double realXirr = null;
    if (nominalXirr != null && Double.isFinite(nominalXirr) && cpiPercent != null) {
      double normalizedCpi = cpiPercent / 100.0;
      if (normalizedCpi > -1.0) {
        realXirr = (1.0 + nominalXirr) / (1.0 + normalizedCpi) - 1.0;
      }
    }
    return new RealReturn(realProfitAmount, realProfitPercent, realXirr);
  }

  static Double compute(
      List<CashFlow> flows,
      List<CostLot> lots,
      Map<Integer, Map<Integer, BigDecimal>> monthlyCpiByYear,
      Double fallbackCpiPercent,
      LocalDateTime atDate) {
    Double hurdle = null;
    if (!monthlyCpiByYear.isEmpty() && !flows.isEmpty()) {
      hurdle = cpiPath(flows, monthlyCpiByYear, atDate);
    }
    if (hurdle == null && fallbackCpiPercent != null && !lots.isEmpty()) {
      hurdle = compound(lots, fallbackCpiPercent, atDate);
    }
    return hurdle;
  }

  static double compound(List<CostLot> lots, double cpiPercent, LocalDateTime atDate) {
    if (lots.isEmpty()) {
      return 0.0;
    }
    double normalizedCpi = cpiPercent / 100.0;
    long atMs = Xirr.epochMillis(atDate);
    double totalHurdle = 0.0;
    for (CostLot lot : lots) {
      if (lot.executedAt() == null || !Double.isFinite(lot.cost())) {
        continue;
      }
      double deltaYears = Math.max(0.0, (atMs - Xirr.epochMillis(lot.executedAt())) / MS_PER_YEAR);
      totalHurdle += lot.cost() * Math.pow(1.0 + normalizedCpi, deltaYears);
    }
    return totalHurdle;
  }

  static Double cpiPath(
      List<CashFlow> flows,
      Map<Integer, Map<Integer, BigDecimal>> monthlyCpiByYear,
      LocalDateTime atDate) {
    if (flows.isEmpty() || monthlyCpiByYear.isEmpty()) {
      return null;
    }
    LocalDate targetDate = atDate.toLocalDate();
    double totalHurdle = 0.0;
    for (CashFlow flow : flows) {
      if (flow.date() == null || !Double.isFinite(flow.amount())) {
        continue;
      }
      LocalDate flowDate = flow.date().toLocalDate();
      if (flowDate.isAfter(targetDate)) {
        continue;
      }
      Double factor = cpiFactor(flowDate, targetDate, monthlyCpiByYear);
      if (factor == null) {
        return null;
      }
      totalHurdle += -flow.amount() * factor;
    }
    return totalHurdle;
  }

  private static Double cpiFactor(
      LocalDate fromDate, LocalDate toDate, Map<Integer, Map<Integer, BigDecimal>> monthlyCpiByYear) {
    if (!toDate.isAfter(fromDate)) {
      return 1.0;
    }
    YearMonth startMonth = YearMonth.from(fromDate);
    YearMonth endMonth = YearMonth.from(toDate);
    double factor = 1.0;
    for (YearMonth month = startMonth; !month.isAfter(endMonth); month = month.plusMonths(1)) {
      BigDecimal cpi = latestPublishedCpi(monthlyCpiByYear, month);
      if (cpi == null) {
        return null;
      }
      double fraction = monthFraction(month, startMonth, endMonth, fromDate, toDate);
      if (fraction > 0.0) {
        double annualRate = Math.max(-0.99, cpi.doubleValue() / 100.0);
        factor *= Math.pow(1.0 + annualRate, fraction / 12.0);
      }
    }
    return factor;
  }

  private static double monthFraction(
      YearMonth month, YearMonth startMonth, YearMonth endMonth, LocalDate fromDate, LocalDate toDate) {
    double monthLength = month.lengthOfMonth();
    if (startMonth.equals(endMonth)) {
      return ChronoUnit.DAYS.between(fromDate, toDate) / monthLength;
    }
    if (month.equals(startMonth)) {
      return (monthLength - fromDate.getDayOfMonth() + 1.0) / monthLength;
    }
    if (month.equals(endMonth)) {
      return Math.max(0.0, toDate.getDayOfMonth() - 1.0) / monthLength;
    }
    return 1.0;
  }

  // CPI is published with a delay, so recent months reuse the last known value
  private static BigDecimal latestPublishedCpi(
      Map<Integer, Map<Integer, BigDecimal>> monthlyCpiByYear, YearMonth month) {
    for (int lag = 0; lag <= MAX_CPI_LAG_MONTHS; lag++) {
      YearMonth candidate = month.minusMonths(lag);
      Map<Integer, BigDecimal> byMonth = monthlyCpiByYear.get(candidate.getYear());
      BigDecimal cpi = byMonth != null ? byMonth.get(candidate.getMonthValue()) : null;
      if (cpi != null) {
        return cpi;
      }
    }
    return null;
  }
}
