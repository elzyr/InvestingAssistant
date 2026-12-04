package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class Xirr {

  static final int MIN_DAYS = 30;
  static final long MS_PER_DAY = 86_400_000L;
  private static final double MS_PER_YEAR = 365.0 * MS_PER_DAY;
  private static final double[] BRACKET_CANDIDATES = {
    -0.9, -0.7, -0.5, -0.3, -0.1, 0.0, 0.5, 1.0, 5.0, 50.0, 500.0
  };

  private record YearAmount(double amount, double years) {}

  private record TimedAmount(double amount, long timeMs) {}

  private Xirr() {}

  static long epochMillis(LocalDateTime dateTime) {
    return dateTime.toInstant(ZoneOffset.UTC).toEpochMilli();
  }

  static Double forHolding(List<CashFlow> flows, double terminalValue, LocalDateTime terminalDate) {
    if (flows == null || flows.isEmpty() || terminalDate == null) {
      return null;
    }
    long earliestMs = Long.MAX_VALUE;
    for (CashFlow flow : flows) {
      if (flow != null && flow.date() != null) {
        earliestMs = Math.min(earliestMs, epochMillis(flow.date()));
      }
    }
    if (earliestMs == Long.MAX_VALUE) {
      return null;
    }
    long daysElapsed =
        Math.max(0L, Math.round((epochMillis(terminalDate) - earliestMs) / (double) MS_PER_DAY));
    if (daysElapsed < MIN_DAYS) {
      return null;
    }
    List<CashFlow> withTerminal = new ArrayList<>(flows.size() + 1);
    withTerminal.addAll(flows);
    withTerminal.add(new CashFlow(terminalValue, terminalDate));
    return solve(withTerminal, 0.1);
  }

  static List<CashFlow> withTaxOutflow(List<CashFlow> flows, BigDecimal tax, LocalDateTime date) {
    if (tax == null || tax.signum() <= 0 || date == null) {
      return flows;
    }
    List<CashFlow> augmented = new ArrayList<>(flows.size() + 1);
    augmented.addAll(flows);
    augmented.add(new CashFlow(-tax.doubleValue(), date));
    return augmented;
  }

  static Double solve(List<CashFlow> cashFlows, double guess) {
    List<YearAmount> flows = toYearAmounts(cashFlows);
    if (flows == null) {
      return null;
    }
    double totalAmount = 0.0;
    for (YearAmount flow : flows) {
      totalAmount += flow.amount();
    }
    if (Math.abs(totalAmount) < 1e-9) {
      return 0.0;
    }
    Double newtonRate = newton(flows, guess);
    return newtonRate != null ? newtonRate : bisect(flows);
  }

  private static List<YearAmount> toYearAmounts(List<CashFlow> cashFlows) {
    if (cashFlows == null || cashFlows.size() < 2) {
      return null;
    }
    boolean hasPositive = false;
    boolean hasNegative = false;
    List<TimedAmount> timed = new ArrayList<>(cashFlows.size());
    for (CashFlow flow : cashFlows) {
      if (flow == null || flow.date() == null || !Double.isFinite(flow.amount())) {
        return null;
      }
      hasPositive |= flow.amount() > 0;
      hasNegative |= flow.amount() < 0;
      timed.add(new TimedAmount(flow.amount(), epochMillis(flow.date())));
    }
    if (!hasPositive || !hasNegative) {
      return null;
    }
    timed.sort(Comparator.comparingLong(TimedAmount::timeMs));
    long minTime = timed.getFirst().timeMs();
    if (timed.getLast().timeMs() == minTime) {
      return null;
    }
    List<YearAmount> flows = new ArrayList<>(timed.size());
    for (TimedAmount amount : timed) {
      flows.add(new YearAmount(amount.amount(), (amount.timeMs() - minTime) / MS_PER_YEAR));
    }
    return flows;
  }

  private static double npv(List<YearAmount> flows, double rate) {
    double base = 1.0 + rate;
    if (base <= 0.0) {
      return Double.NaN;
    }
    double sum = 0.0;
    for (YearAmount flow : flows) {
      sum += flow.years() == 0.0 ? flow.amount() : flow.amount() / Math.pow(base, flow.years());
    }
    return sum;
  }

  private static Double newton(List<YearAmount> flows, double guess) {
    double rate = Double.isFinite(guess) && guess > -0.999 ? guess : 0.1;
    for (int i = 0; i < 60; i++) {
      double base = 1.0 + rate;
      if (base <= 0.0) {
        return null;
      }
      double value = 0.0;
      double derivative = 0.0;
      for (YearAmount flow : flows) {
        if (flow.years() == 0.0) {
          value += flow.amount();
        } else {
          double factor = Math.pow(base, flow.years());
          value += flow.amount() / factor;
          derivative -= (flow.years() * flow.amount()) / (factor * base);
        }
      }
      if (!Double.isFinite(value) || !Double.isFinite(derivative)) {
        return null;
      }
      if (Math.abs(value) < 1e-8) {
        return Double.isFinite(rate) ? rate : null;
      }
      if (Math.abs(derivative) < 1e-12) {
        return null;
      }
      double next = rate - value / derivative;
      if (!Double.isFinite(next) || next <= -0.9999 || next > 10_000.0) {
        return null;
      }
      if (Math.abs(next - rate) < 1e-8) {
        return next;
      }
      rate = next;
    }
    return null;
  }

  private static Double bisect(List<YearAmount> flows) {
    double lower = -0.9999;
    double upper = 10.0;
    double npvLower = npv(flows, lower);
    double npvUpper = npv(flows, upper);
    if (!hasSignChange(npvLower, npvUpper)) {
      double previous = BRACKET_CANDIDATES[0];
      double npvPrevious = npv(flows, previous);
      for (int i = 1; i < BRACKET_CANDIDATES.length; i++) {
        double candidate = BRACKET_CANDIDATES[i];
        double npvCandidate = npv(flows, candidate);
        if (hasSignChange(npvPrevious, npvCandidate)) {
          lower = previous;
          upper = candidate;
          npvLower = npvPrevious;
          npvUpper = npvCandidate;
          break;
        }
        previous = candidate;
        npvPrevious = npvCandidate;
      }
    }
    if (!hasSignChange(npvLower, npvUpper)) {
      return null;
    }
    for (int i = 0; i < 100; i++) {
      double mid = (lower + upper) / 2.0;
      double npvMid = npv(flows, mid);
      if (!Double.isFinite(npvMid)) {
        return null;
      }
      if (Math.abs(npvMid) < 1e-8 || (upper - lower) / 2.0 < 1e-8) {
        return mid;
      }
      if (npvLower * npvMid <= 0.0) {
        upper = mid;
      } else {
        lower = mid;
        npvLower = npvMid;
      }
    }
    return (lower + upper) / 2.0;
  }

  private static boolean hasSignChange(double first, double second) {
    return Double.isFinite(first) && Double.isFinite(second) && first * second <= 0.0;
  }
}
