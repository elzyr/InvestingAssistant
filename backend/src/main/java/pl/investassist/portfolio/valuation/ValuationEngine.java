package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationPositionDto;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationSummaryDto;

public final class ValuationEngine {

  public record ProjectionSeed(
      BigDecimal startTotalValue,
      BigDecimal startBondValue,
      BigDecimal startInvestedCapital,
      BigDecimal fixedBondYieldPct,
      BigDecimal indexedBondYieldPct,
      BigDecimal currentCpiPct,
      List<EquityWeight> equityWeights,
      BondComposition bondComposition) {}

  public record BondComposition(
      BigDecimal fixedValue,
      BigDecimal indexedValue,
      Integer averageTermMonths,
      Integer averageRemainingMonths) {}

  public record ValuationWithSeed(PortfolioValuationResponse valuation, ProjectionSeed seed) {}

  public record EquityWeight(
      String symbol,
      String name,
      String categoryCode,
      String quoteCurrency,
      BigDecimal valueBase,
      BigDecimal weightPct) {}

  private record Evaluation(
      PortfolioSnapshot snapshot,
      List<ValuationPositionDto> positions,
      LocalDate date,
      BigDecimal currentCpi) {}

  private ValuationEngine() {}

  public static PortfolioValuationResponse evaluate(ValuationInput input) {
    return valuationOf(input, run(input));
  }

  public static ValuationWithSeed evaluateWithSeed(ValuationInput input) {
    Evaluation evaluation = run(input);
    return new ValuationWithSeed(valuationOf(input, evaluation), seedOf(evaluation));
  }

  private static PortfolioValuationResponse valuationOf(ValuationInput input, Evaluation evaluation) {
    return new PortfolioValuationResponse(
        input.portfolio().getId(),
        input.baseCurrency(),
        input.taxMode(),
        summary(input, evaluation),
        evaluation.positions());
  }

  private static ProjectionSeed seedOf(Evaluation evaluation) {
    return ProjectionStatistics.seed(
        evaluation.snapshot(), evaluation.positions(), evaluation.date(), evaluation.currentCpi());
  }

  private static Evaluation run(ValuationInput input) {
    Ledger ledger = Ledger.replayAll(input.market().instruments(), input.transactions());
    HoldingValuer.Context context = HoldingValuer.Context.of(input, input.market().today());

    PortfolioSnapshot snapshot = PortfolioSnapshot.of(ledger, context);
    List<ValuationPositionDto> positions = ValuationPositions.map(snapshot, context);
    return new Evaluation(snapshot, positions, context.date(), input.market().inflation().currentCpi());
  }

  private static ValuationSummaryDto summary(ValuationInput input, Evaluation evaluation) {
    PortfolioSnapshot snapshot = evaluation.snapshot();
    BigDecimal currentCpi = evaluation.currentCpi();
    Double cpiPercent = currentCpi != null ? currentCpi.doubleValue() : null;
    List<CashFlow> xirrFlows = snapshot.netCashFlows();
    double value = snapshot.displayValue().doubleValue();
    Double portfolioXirr = Xirr.forHolding(xirrFlows, value, input.market().now());
    Double hurdle = InflationHurdle.compute(
        xirrFlows,
        snapshot.activeCostLots(),
        input.market().inflation().monthlyByYear(),
        cpiPercent,
        input.market().now());
    InflationHurdle.RealReturn realReturn = InflationHurdle.realReturn(hurdle, value, cpiPercent, portfolioXirr);

    BigDecimal previousGrossValue = snapshot.grossTotalValue().subtract(snapshot.totalDailyChange());
    return new ValuationSummaryDto(
        Rounding.scale(snapshot.displayValue(), 2),
        Rounding.scale(snapshot.totalInvested(), 2),
        Rounding.scale(snapshot.netProfit(), 2),
        Rounding.percent(snapshot.netProfit(), snapshot.totalInvested()),
        Rounding.scale(snapshot.grossProfit(), 2),
        Rounding.scale(snapshot.totalTax(), 2),
        Rounding.scale(snapshot.totalDailyChange(), 2),
        Rounding.percent(snapshot.totalDailyChange(), previousGrossValue),
        Rounding.ratioToPercent(portfolioXirr),
        realReturn != null ? Rounding.fromDouble(realReturn.realProfitAmount(), 2) : null,
        realReturn != null && realReturn.realProfitPercent() != null
            ? Rounding.fromDouble(realReturn.realProfitPercent(), 2)
            : null,
        realReturn != null && realReturn.realXirr() != null
            ? Rounding.fromDouble(realReturn.realXirr() * 100.0, 2)
            : null,
        evaluation.positions().size());
  }
}
