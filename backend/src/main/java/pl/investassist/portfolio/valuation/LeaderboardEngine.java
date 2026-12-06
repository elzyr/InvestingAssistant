package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import pl.investassist.common.enums.Currency;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric.Status;
import pl.investassist.portfolio.entity.Transaction;

public final class LeaderboardEngine {

  private record WalkPoint(
      LocalDate date,
      BigDecimal displayValue,
      BigDecimal externalFlow,
      BigDecimal settledTax,
      boolean degraded) {}

  private LeaderboardEngine() {}

  public static Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> compute(
      ValuationInput input, Set<Currency> targetCurrencies) {
    if (targetCurrencies == null || targetCurrencies.isEmpty()) {
      return Map.of();
    }

    List<Transaction> transactions = input.transactions();
    LocalDate today = input.market().today();
    LocalDate earliestTxDate =
        transactions.stream()
            .map(Transaction::getExecutedAt)
            .filter(Objects::nonNull)
            .map(dt -> dt.toLocalDate())
            .min(LocalDate::compareTo)
            .orElse(null);

    if (earliestTxDate == null || earliestTxDate.isAfter(today)) {
      return allWithStatus(targetCurrencies, null, today, Status.EMPTY);
    }
    if (input.market().historyUnavailable()) {
      return allWithStatus(targetCurrencies, earliestTxDate, today, Status.DEGRADED);
    }

    List<WalkPoint> walkPoints;
    try {
      walkPoints = walkCheckpoints(input, transactions, earliestTxDate, today);
    } catch (MarketDataUnavailableException ex) {
      return allWithStatus(targetCurrencies, earliestTxDate, today, Status.DEGRADED);
    }

    String portfolioBase = input.baseCurrency();
    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> results = new LinkedHashMap<>();
    for (Currency targetCurrency : targetCurrencies) {
      if (targetCurrency == null) {
        continue;
      }
      Map<Timeframe, LeaderboardPortfolioMetric> byTimeframe = new EnumMap<>(Timeframe.class);
      for (Timeframe timeframe : Timeframe.values()) {
        byTimeframe.put(
            timeframe,
            computeForTimeframe(
                input, walkPoints, portfolioBase, targetCurrency, timeframe, earliestTxDate, today));
      }
      results.put(targetCurrency, byTimeframe);
    }
    return results;
  }

  private static List<WalkPoint> walkCheckpoints(
      ValuationInput input,
      List<Transaction> transactions,
      LocalDate earliestTxDate,
      LocalDate today) {
    TreeSet<LocalDate> dates = new TreeSet<>();
    for (Timeframe timeframe : Timeframe.values()) {
      LocalDate windowStart = timeframe.resolveStartDate(today, earliestTxDate);
      LocalDate baselineDate = windowStart.minusDays(1);
      if (!earliestTxDate.isAfter(baselineDate) && !baselineDate.isAfter(today)) {
        dates.add(baselineDate);
      }
    }
    for (Transaction tx : transactions) {
      if (tx.getExecutedAt() == null) {
        continue;
      }
      LocalDate flowDate = tx.getExecutedAt().toLocalDate();
      if (flowDate.isAfter(today)) {
        continue;
      }
      LocalDate dayBefore = flowDate.minusDays(1);
      if (!dayBefore.isBefore(earliestTxDate)) {
        dates.add(dayBefore);
      }
      dates.add(flowDate);
    }
    dates.add(today);

    SnapshotWalker walker = new SnapshotWalker(input);
    List<WalkPoint> points = new ArrayList<>(dates.size());
    for (LocalDate date : dates) {
      PortfolioSnapshot snapshot = walker.snapshotAt(date);
      points.add(
          new WalkPoint(
              date,
              snapshot.displayValue(),
              snapshot.externalFlow(),
              snapshot.settledTax(),
              snapshot.degraded()));
    }
    return points;
  }

  private static LeaderboardPortfolioMetric computeForTimeframe(
      ValuationInput input,
      List<WalkPoint> walkPoints,
      String portfolioBase,
      Currency targetCurrency,
      Timeframe timeframe,
      LocalDate earliestTxDate,
      LocalDate today) {
    LocalDate windowStart = timeframe.resolveStartDate(today, earliestTxDate);
    boolean partialPeriod = earliestTxDate.isAfter(windowStart);
    LocalDate baselineDate = windowStart.minusDays(1);
    boolean hasBaseline = !earliestTxDate.isAfter(baselineDate);

    TimeWeightedReturn twr = new TimeWeightedReturn();
    BigDecimal prevExternalFlowBase = BigDecimal.ZERO;
    BigDecimal prevSettledTaxBase = BigDecimal.ZERO;
    BigDecimal cumulativeFlowTarget = BigDecimal.ZERO;
    boolean initialized = !hasBaseline;

    for (WalkPoint point : walkPoints) {
      LocalDate date = point.date();
      if (hasBaseline && date.equals(baselineDate)) {
        if (point.degraded()) {
          return degraded(earliestTxDate, partialPeriod);
        }
        BigDecimal fx = input.market().fxRate(portfolioBase, targetCurrency.name(), date, false);
        if (fx == null) {
          return degraded(earliestTxDate, partialPeriod);
        }
        twr.reset(point.displayValue().multiply(fx), BigDecimal.ZERO, BigDecimal.ZERO);
        prevExternalFlowBase = point.externalFlow();
        prevSettledTaxBase = point.settledTax();
        initialized = true;
        continue;
      }
      if (date.isBefore(windowStart)) {
        continue;
      }
      if (!initialized || point.degraded()) {
        return degraded(earliestTxDate, partialPeriod);
      }
      boolean isToday = date.equals(today);
      BigDecimal fx = input.market().fxRate(portfolioBase, targetCurrency.name(), date, isToday);
      if (fx == null) {
        return degraded(earliestTxDate, partialPeriod);
      }

      BigDecimal netFlowBase =
          point.externalFlow()
              .subtract(prevExternalFlowBase)
              .add(point.settledTax().subtract(prevSettledTaxBase));
      BigDecimal valueTarget = point.displayValue().multiply(fx);
      cumulativeFlowTarget = cumulativeFlowTarget.add(netFlowBase.multiply(fx));
      twr.record(valueTarget, cumulativeFlowTarget, BigDecimal.ZERO);

      prevExternalFlowBase = point.externalFlow();
      prevSettledTaxBase = point.settledTax();
    }

    return new LeaderboardPortfolioMetric(
        twr.percent(), earliestTxDate, partialPeriod, Status.RANKED);
  }

  private static LeaderboardPortfolioMetric degraded(
      LocalDate earliestTxDate, boolean partialPeriod) {
    return new LeaderboardPortfolioMetric(null, earliestTxDate, partialPeriod, Status.DEGRADED);
  }

  private static Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> allWithStatus(
      Set<Currency> targetCurrencies, LocalDate earliestTxDate, LocalDate today, Status status) {
    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> results = new LinkedHashMap<>();
    for (Currency currency : targetCurrencies) {
      if (currency == null) {
        continue;
      }
      Map<Timeframe, LeaderboardPortfolioMetric> byTimeframe = new EnumMap<>(Timeframe.class);
      for (Timeframe timeframe : Timeframe.values()) {
        boolean partial =
            status != Status.EMPTY
                && earliestTxDate != null
                && earliestTxDate.isAfter(timeframe.resolveStartDate(today, earliestTxDate));
        byTimeframe.put(
            timeframe,
            new LeaderboardPortfolioMetric(
                null, status == Status.EMPTY ? null : earliestTxDate, partial, status));
      }
      results.put(currency, byTimeframe);
    }
    return results;
  }
}
