package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse.ProfitContributorDto;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse.TimelinePointDto;
import pl.investassist.portfolio.entity.Transaction;

public final class TimelineEngine {

  private static final int DENSE_MONTHS = 3;
  private static final int MIN_SPARSE_STEP_DAYS = 3;
  private static final int MAX_SPARSE_POINTS = 300;
  private static final int TOP_LIMIT = 5;
  private static final String OTHER = "OTHER";

  private record Walk(List<LocalDate> dates, List<PortfolioSnapshot> snapshots, boolean degraded) {}

  private record Row(
      String key,
      String name,
      String symbol,
      String category,
      BigDecimal valuation,
      BigDecimal cost,
      BigDecimal netProfit,
      boolean other) {}

  private TimelineEngine() {}

  public static PortfolioTimelineResponse build(ValuationInput input, Timeframe timeframe) {
    List<Transaction> transactions = input.transactions();
    if (transactions.isEmpty()) {
      return new PortfolioTimelineResponse(
          input.portfolio().getId(),
          input.baseCurrency(),
          timeframe,
          input.taxMode(),
          List.of(),
          List.of(),
          input.market().historyUnavailable());
    }
    LocalDate today = input.market().now().toLocalDate();
    LocalDate earliestDate = transactions.getFirst().getExecutedAt().toLocalDate();
    LocalDate startDate = timeframe.resolveStartDate(today, earliestDate);

    Walk walk = walk(input, sampleDates(startDate, today));
    List<TimelinePointDto> points = points(walk);
    List<ProfitContributorDto> latestContributors =
        points.isEmpty() ? List.of() : points.getLast().contributors();
    return new PortfolioTimelineResponse(
        input.portfolio().getId(),
        input.baseCurrency(),
        timeframe,
        input.taxMode(),
        points,
        latestContributors,
        walk.degraded() || input.market().historyUnavailable());
  }

  private static Walk walk(ValuationInput input, List<LocalDate> sampleDates) {
    SnapshotWalker walker = new SnapshotWalker(input);
    List<PortfolioSnapshot> snapshots = new ArrayList<>(sampleDates.size());
    for (LocalDate date : sampleDates) {
      snapshots.add(walker.snapshotAt(date));
    }
    return new Walk(sampleDates, snapshots, walker.degraded());
  }

  private static List<LocalDate> sampleDates(LocalDate startDate, LocalDate endDate) {
    if (!startDate.isBefore(endDate)) {
      return List.of(endDate);
    }
    LocalDate denseFrom = endDate.minusMonths(DENSE_MONTHS);
    long sparseDays = Math.max(0, ChronoUnit.DAYS.between(startDate, denseFrom));
    int sparseStep = (int) Math.max(MIN_SPARSE_STEP_DAYS, Math.ceilDiv(sparseDays, MAX_SPARSE_POINTS));
    Set<LocalDate> dates = new TreeSet<>();
    dates.add(startDate);
    for (LocalDate date = endDate; date.isAfter(startDate); date = date.minusDays(date.isAfter(denseFrom) ? 1 : sparseStep)) {
      dates.add(date);
    }
    return new ArrayList<>(dates);
  }

  private static List<TimelinePointDto> points(Walk walk) {
    List<List<ProfitContributorDto>> contributors = rank(walk.snapshots());
    List<TimelinePointDto> points = new ArrayList<>(walk.dates().size());
    for (int index = 0; index < walk.dates().size(); index++) {
      PortfolioSnapshot snapshot = walk.snapshots().get(index);
      points.add(new TimelinePointDto(
          walk.dates().get(index),
          Rounding.scale(snapshot.displayValue(), 2),
          Rounding.scale(snapshot.totalInvested(), 2),
          Rounding.scale(snapshot.netProfit(), 2),
          Rounding.percent(snapshot.netProfit(), snapshot.totalInvested()),
          contributors.get(index)));
    }
    return points;
  }

  private static List<List<ProfitContributorDto>> rank(List<PortfolioSnapshot> snapshots) {
    if (snapshots.isEmpty()) {
      return List.of();
    }
    List<Map<String, Holding>> holdingsPerSnapshot = new ArrayList<>(snapshots.size());
    for (PortfolioSnapshot snapshot : snapshots) {
      Map<String, Holding> byKey = new LinkedHashMap<>();
      snapshot.holdings().forEach(holding -> byKey.put(holding.key(), holding));
      holdingsPerSnapshot.add(byKey);
    }
    Map<String, Holding> metaByKey = firstSeen(holdingsPerSnapshot);
    List<String> sortedKeys = sortedKeys(snapshots, holdingsPerSnapshot, metaByKey);
    boolean hasOther = sortedKeys.size() > TOP_LIMIT;
    List<String> topKeys = hasOther ? sortedKeys.subList(0, TOP_LIMIT) : sortedKeys;
    List<String> otherKeys = hasOther ? sortedKeys.subList(TOP_LIMIT, sortedKeys.size()) : List.of();

    List<List<ProfitContributorDto>> ranked = new ArrayList<>(snapshots.size());
    for (int index = 0; index < snapshots.size(); index++) {
      PortfolioSnapshot snapshot = snapshots.get(index);
      Map<String, Holding> current = holdingsPerSnapshot.get(index);
      List<Row> rows = new ArrayList<>();
      for (String key : topKeys) {
        rows.add(row(metaByKey.get(key), snapshot, current.get(key)));
      }
      if (hasOther) {
        rows.add(otherRow(otherKeys, snapshot, current));
      }
      ranked.add(toDtos(rows, snapshot.totalInvested()));
    }
    return ranked;
  }

  private static List<String> sortedKeys(
      List<PortfolioSnapshot> snapshots,
      List<Map<String, Holding>> holdingsPerSnapshot,
      Map<String, Holding> metaByKey) {
    Map<String, BigDecimal> maxAbsProfit = new HashMap<>();
    for (int index = 0; index < snapshots.size(); index++) {
      PortfolioSnapshot snapshot = snapshots.get(index);
      for (Holding holding : holdingsPerSnapshot.get(index).values()) {
        maxAbsProfit.merge(holding.key(), snapshot.taxOf(holding).netProfit().abs(), BigDecimal::max);
      }
    }
    PortfolioSnapshot lastSnapshot = snapshots.getLast();
    Map<String, Holding> latest = holdingsPerSnapshot.getLast();
    List<String> keys = new ArrayList<>(metaByKey.keySet());
    keys.sort(Comparator
        .<String, BigDecimal>comparing(key -> latest.containsKey(key)
            ? lastSnapshot.taxOf(latest.get(key)).netProfit().abs()
            : BigDecimal.ZERO)
        .reversed()
        .thenComparing(Comparator.<String, BigDecimal>comparing(key -> maxAbsProfit.get(key)).reversed())
        .thenComparing(Comparator.naturalOrder()));
    return keys;
  }

  private static Map<String, Holding> firstSeen(List<Map<String, Holding>> holdingsPerSnapshot) {
    Map<String, Holding> first = new LinkedHashMap<>();
    for (Map<String, Holding> holdings : holdingsPerSnapshot) {
      holdings.values().forEach(holding -> first.putIfAbsent(holding.key(), holding));
    }
    return first;
  }

  private static Row row(Holding meta, PortfolioSnapshot snapshot, Holding current) {
    if (current == null) {
      return new Row(
          meta.key(), meta.name(), meta.symbol(), meta.categoryCode(),
          BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false);
    }
    return new Row(
        meta.key(),
        meta.name(),
        meta.symbol(),
        meta.categoryCode(),
        snapshot.displayValueOf(current),
        current.costBase(),
        snapshot.taxOf(current).netProfit(),
        false);
  }

  private static Row otherRow(List<String> otherKeys, PortfolioSnapshot snapshot, Map<String, Holding> current) {
    BigDecimal valuation = BigDecimal.ZERO;
    BigDecimal cost = BigDecimal.ZERO;
    BigDecimal netProfit = BigDecimal.ZERO;
    for (String key : otherKeys) {
      Holding holding = current.get(key);
      if (holding != null) {
        valuation = valuation.add(snapshot.displayValueOf(holding));
        cost = cost.add(holding.costBase());
        netProfit = netProfit.add(snapshot.taxOf(holding).netProfit());
      }
    }
    return new Row(OTHER, OTHER, OTHER, OTHER, valuation, cost, netProfit, true);
  }

  private static List<ProfitContributorDto> toDtos(List<Row> rows, BigDecimal pointCost) {
    BigDecimal totalAbsProfit = BigDecimal.ZERO;
    for (Row row : rows) {
      totalAbsProfit = totalAbsProfit.add(row.netProfit().abs());
    }
    List<ProfitContributorDto> dtos = new ArrayList<>(rows.size());
    for (Row row : rows) {
      dtos.add(new ProfitContributorDto(
          row.key(),
          row.name(),
          row.symbol(),
          row.category(),
          Rounding.scale(row.valuation(), 2),
          Rounding.scale(row.cost(), 2),
          Rounding.scale(row.netProfit(), 2),
          Rounding.percent(row.netProfit(), pointCost, 2),
          Rounding.percent(row.netProfit(), totalAbsProfit, 1),
          row.other()));
    }
    return dtos;
  }
}
