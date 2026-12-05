package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import pl.investassist.portfolio.dto.response.AnnualReportResponse;
import pl.investassist.portfolio.dto.response.AnnualReportResponse.MonthStatus;
import pl.investassist.portfolio.dto.response.AnnualReportResponse.MonthlyCategoryDto;
import pl.investassist.portfolio.dto.response.AnnualReportResponse.MonthlyPositionDto;
import pl.investassist.portfolio.dto.response.AnnualReportResponse.MonthlyReportDto;
import pl.investassist.portfolio.entity.Transaction;

public final class AnnualReportEngine {

  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;

  private record Checkpoint(
      BigDecimal value,
      BigDecimal grossProfit,
      BigDecimal netProfit,
      BigDecimal externalFlow,
      Map<String, BigDecimal> positionNetProfit,
      boolean present) {}

  private record MonthOutcome(MonthlyReportDto report, Checkpoint next) {}

  private AnnualReportEngine() {}

  /** Modified-Dietz denominator: start value plus positive net additions since the start. */
  private static BigDecimal dietzBase(BigDecimal startValue, BigDecimal startFlow, BigDecimal endFlow) {
    return startValue.add(endFlow.subtract(startFlow).max(BigDecimal.ZERO));
  }

  public static AnnualReportResponse build(ValuationInput input, int year) {
    ReportRun run = new ReportRun(input, year);
    Checkpoint baseline = run.baseline();
    Checkpoint previous = baseline;
    List<MonthlyReportDto> months = new ArrayList<>(12);
    MonthlyReportDto latest = null;
    BigDecimal latestExternalFlow = BigDecimal.ZERO;
    for (int monthIndex = 0; monthIndex < 12; monthIndex++) {
      MonthStatus skipped = run.skippedStatus(YearMonth.of(year, monthIndex + 1));
      if (skipped != null) {
        months.add(emptyMonth(monthIndex, skipped));
        continue;
      }
      MonthOutcome outcome = run.recordMonth(monthIndex, previous);
      months.add(outcome.report());
      previous = outcome.next();
      latest = outcome.report();
      latestExternalFlow = previous.externalFlow();
    }
    return run.response(months, latest, baseline, latestExternalFlow);
  }

  private static final class ReportRun {
    private final ValuationInput input;
    private final int year;
    private final LocalDateTime now;
    private final LocalDate today;
    private final LocalDate earliestDate;
    private final SnapshotWalker walker;
    private final TimeWeightedReturn timeWeightedReturn = new TimeWeightedReturn();

    private ReportRun(ValuationInput input, int year) {
      this.input = input;
      this.year = year;
      this.now = input.market().now();
      this.today = now.toLocalDate();
      List<Transaction> transactions = input.transactions();
      this.earliestDate =
          transactions.isEmpty() ? null : transactions.getFirst().getExecutedAt().toLocalDate();
      this.walker = new SnapshotWalker(input);
    }

    private Checkpoint baseline() {
      LocalDate previousYearEnd = LocalDate.of(year - 1, 12, 31);
      boolean present = earliestDate != null
          && !earliestDate.isAfter(previousYearEnd)
          && !previousYearEnd.isAfter(today);
      if (!present) {
        return new Checkpoint(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, Map.of(), false);
      }
      PortfolioSnapshot snapshot = walker.snapshotAt(previousYearEnd);
      BigDecimal value = snapshot.displayValue();
      BigDecimal externalFlow = snapshot.externalFlow();
      timeWeightedReturn.reset(value, externalFlow, snapshot.settledTax());
      return new Checkpoint(
          value,
          Rounding.scale(snapshot.grossProfit(), 2),
          Rounding.scale(snapshot.netProfit(), 2),
          externalFlow,
          netProfitByKey(snapshot),
          true);
    }

    private MonthStatus skippedStatus(YearMonth month) {
      if (month.atDay(1).isAfter(today)) {
        return MonthStatus.FUTURE;
      }
      if (earliestDate == null || month.atEndOfMonth().isBefore(earliestDate)) {
        return MonthStatus.BEFORE_PORTFOLIO;
      }
      return null;
    }

    private MonthOutcome recordMonth(int monthIndex, Checkpoint previous) {
      YearMonth month = YearMonth.of(year, monthIndex + 1);
      boolean currentMonth = year == today.getYear() && monthIndex + 1 == today.getMonthValue();
      LocalDate targetDate = currentMonth ? today : month.atEndOfMonth();
      LocalDateTime targetDateTime = currentMonth ? now : month.atEndOfMonth().atTime(23, 59, 59);

      // Value the portfolio around each cash flow so deposits do not dilute TWR
      for (LocalDate date : flowCheckpoints(month.atDay(1), targetDate)) {
        PortfolioSnapshot checkpoint = walker.snapshotAt(date);
        timeWeightedReturn.record(
            checkpoint.displayValue(), checkpoint.externalFlow(), checkpoint.settledTax());
      }
      PortfolioSnapshot snapshot = walker.snapshotAt(targetDate);
      BigDecimal externalFlow = snapshot.externalFlow();
      timeWeightedReturn.record(snapshot.displayValue(), externalFlow, snapshot.settledTax());

      MonthlyReportDto report = monthReport(monthIndex, snapshot, previous, externalFlow, targetDateTime);
      Checkpoint next = new Checkpoint(
          report.portfolioValue(),
          report.profitGross(),
          report.profitNet(),
          externalFlow,
          netProfitByKey(snapshot),
          true);
      return new MonthOutcome(report, next);
    }

    private MonthlyReportDto monthReport(
        int monthIndex,
        PortfolioSnapshot snapshot,
        Checkpoint previous,
        BigDecimal externalFlow,
        LocalDateTime targetDateTime) {
      BigDecimal cpi = input.market().reportCpi(year, monthIndex + 1);
      BigDecimal displayValue = snapshot.displayValue();
      BigDecimal scaledValue = Rounding.scale(displayValue, 2);
      BigDecimal totalInvested = snapshot.totalInvested();
      BigDecimal scaledNetProfit = Rounding.scale(snapshot.netProfit(), 2);
      BigDecimal returnNetPct = Rounding.percent(snapshot.netProfit(), totalInvested);

      BigDecimal monthChange = scaledNetProfit;
      BigDecimal monthChangePct = returnNetPct;
      if (previous.present()) {
        monthChange = scaledNetProfit.subtract(previous.netProfit()).setScale(2, RoundingMode.HALF_UP);
        monthChangePct = previous.value().signum() > 0
            ? Rounding.percent(
                monthChange, dietzBase(previous.value(), previous.externalFlow(), externalFlow))
            : returnNetPct;
      }
      return new MonthlyReportDto(
          monthIndex,
          MonthStatus.RECORDED,
          scaledValue,
          Rounding.scale(totalInvested, 2),
          Rounding.scale(snapshot.grossProfit(), 2),
          Rounding.percent(snapshot.grossProfit(), totalInvested),
          scaledNetProfit,
          returnNetPct,
          monthChange,
          monthChangePct,
          cpi != null ? Rounding.scale(cpi, 1) : null,
          realProfitPercent(snapshot, cpi, targetDateTime),
          categories(snapshot, displayValue),
          positions(snapshot, displayValue, previous.positionNetProfit()));
    }

    private BigDecimal realProfitPercent(
        PortfolioSnapshot snapshot, BigDecimal monthInflation, LocalDateTime targetDateTime) {
      if (monthInflation == null) {
        return null;
      }
      Double hurdle = InflationHurdle.compute(
          snapshot.netCashFlows(),
          snapshot.activeCostLots(),
          input.market().inflation().monthlyByYear(),
          monthInflation.doubleValue(),
          targetDateTime);
      InflationHurdle.RealReturn realReturn =
          InflationHurdle.realReturn(hurdle, snapshot.displayValue().doubleValue(), null, null);
      return realReturn != null && realReturn.realProfitPercent() != null
          ? Rounding.fromDouble(realReturn.realProfitPercent(), 2)
          : null;
    }

    private Set<LocalDate> flowCheckpoints(LocalDate from, LocalDate target) {
      Set<LocalDate> dates = new TreeSet<>();
      for (Transaction transaction : input.transactions()) {
        LocalDate flowDate = transaction.getExecutedAt().toLocalDate();
        if (flowDate.isBefore(from) || flowDate.isAfter(target)) {
          continue;
        }
        for (LocalDate date : List.of(flowDate.minusDays(1), flowDate)) {
          if (!date.isBefore(from) && !date.isBefore(earliestDate) && date.isBefore(target)) {
            dates.add(date);
          }
        }
      }
      return dates;
    }

    private AnnualReportResponse response(
        List<MonthlyReportDto> months,
        MonthlyReportDto latest,
        Checkpoint baseline,
        BigDecimal latestExternalFlow) {
      BigDecimal value = latest != null ? latest.portfolioValue() : BigDecimal.ZERO;
      BigDecimal invested = latest != null ? latest.investedTotal() : BigDecimal.ZERO;
      BigDecimal profitGross =
          latest != null ? latest.profitGross().subtract(baseline.grossProfit()) : BigDecimal.ZERO;
      BigDecimal profitNet =
          latest != null ? latest.profitNet().subtract(baseline.netProfit()) : BigDecimal.ZERO;
      BigDecimal capitalBase = baseline.value().signum() > 0
          ? dietzBase(baseline.value(), baseline.externalFlow(), latestExternalFlow)
          : invested;
      return new AnnualReportResponse(
          input.portfolio().getId(),
          input.baseCurrency(),
          year,
          input.taxMode(),
          availableYears(),
          value,
          invested,
          profitGross,
          Rounding.percent(profitGross, capitalBase),
          profitNet,
          Rounding.percent(profitNet, capitalBase),
          timeWeightedReturn.percent(),
          latest != null ? latest.realProfitPct() : null,
          averageCpi(months),
          months,
          walker.degraded() || input.market().historyUnavailable());
    }

    private static BigDecimal averageCpi(List<MonthlyReportDto> months) {
      List<BigDecimal> values = months.stream()
          .filter(month -> month.status() == MonthStatus.RECORDED)
          .map(MonthlyReportDto::cpiInflation)
          .filter(cpi -> cpi != null)
          .toList();
      if (values.isEmpty()) {
        return null;
      }
      return values.stream()
          .reduce(BigDecimal.ZERO, BigDecimal::add)
          .divide(BigDecimal.valueOf(values.size()), 1, RoundingMode.HALF_UP);
    }

    private List<Integer> availableYears() {
      Set<Integer> years = new TreeSet<>(Comparator.reverseOrder());
      int currentYear = Math.clamp(today.getYear(), MIN_YEAR, MAX_YEAR);
      years.add(currentYear);
      if (earliestDate != null) {
        int firstYear = Math.clamp(earliestDate.getYear(), MIN_YEAR, MAX_YEAR);
        for (int candidate = firstYear; candidate <= currentYear; candidate++) {
          years.add(candidate);
        }
      }
      if (year >= MIN_YEAR && year <= MAX_YEAR) {
        years.add(year);
      }
      return List.copyOf(years);
    }
  }

  private static MonthlyReportDto emptyMonth(int monthIndex, MonthStatus status) {
    return new MonthlyReportDto(
        monthIndex,
        status,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        null,
        null,
        List.of(),
        List.of());
  }

  private static List<MonthlyCategoryDto> categories(PortfolioSnapshot snapshot, BigDecimal displayValue) {
    List<MonthlyCategoryDto> rows = new ArrayList<>();
    for (PortfolioSnapshot.CategoryTotals category : snapshot.categoryTotals().values()) {
      BigDecimal invested = category.invested().max(BigDecimal.ZERO);
      BigDecimal value = category.currentValue().max(BigDecimal.ZERO);
      rows.add(new MonthlyCategoryDto(
          category.categoryCode(),
          Rounding.scale(invested, 2),
          Rounding.scale(value, 2),
          Rounding.scale(category.profitGross(), 2),
          Rounding.scale(category.profitNet(), 2),
          Rounding.percent(category.profitGross(), invested),
          Rounding.percent(category.profitNet(), invested),
          Rounding.percent(value, displayValue)));
    }
    return rows;
  }

  private static Map<String, BigDecimal> netProfitByKey(PortfolioSnapshot snapshot) {
    Map<String, BigDecimal> netProfit = new LinkedHashMap<>();
    for (Holding holding : snapshot.holdings()) {
      netProfit.put(holding.key(), Rounding.scale(snapshot.taxOf(holding).netProfit(), 2));
    }
    return netProfit;
  }

  private static List<MonthlyPositionDto> positions(
      PortfolioSnapshot snapshot,
      BigDecimal displayValue,
      Map<String, BigDecimal> previousNetProfit) {
    List<MonthlyPositionDto> rows = new ArrayList<>();
    for (Holding holding : snapshot.holdings()) {
      TaxPolicy.PositionTax tax = snapshot.taxOf(holding);
      BigDecimal invested = holding.costBase().max(BigDecimal.ZERO);
      BigDecimal value = snapshot.displayValueOf(holding).max(BigDecimal.ZERO);
      BigDecimal netProfit = Rounding.scale(tax.netProfit(), 2);
      BigDecimal monthChange = netProfit
          .subtract(previousNetProfit.getOrDefault(holding.key(), BigDecimal.ZERO))
          .setScale(2, RoundingMode.HALF_UP);
      if (invested.signum() == 0 && value.signum() == 0 && monthChange.signum() == 0) {
        continue;
      }
      rows.add(new MonthlyPositionDto(
          holding.key(),
          holding.symbol(),
          holding.name(),
          holding.categoryCode(),
          Rounding.scale(invested, 2),
          Rounding.scale(value, 2),
          Rounding.scale(tax.grossProfit(), 2),
          netProfit,
          monthChange,
          Rounding.percent(tax.grossProfit(), invested),
          Rounding.percent(tax.netProfit(), invested),
          Rounding.percent(value, displayValue)));
    }
    rows.sort(Comparator.comparing(MonthlyPositionDto::currentValue).reversed()
        .thenComparing(MonthlyPositionDto::symbol));
    return rows;
  }
}
