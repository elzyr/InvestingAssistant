package pl.investassist.marketdata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.port.MarketDataPort.MonteCarloEquityHolding;
import pl.investassist.marketdata.port.MarketDataPort.MonteCarloRequest;

public final class EquityHoldingsCapper {

  // Limit enforced by the market-data service
  public static final int MAX_HOLDINGS = 50;

  private EquityHoldingsCapper() {}

  // Smaller holdings are dropped and their value spread over the largest ones
  public static MonteCarloRequest cap(MonteCarloRequest request) {
    List<MonteCarloEquityHolding> holdings = request.equityHoldings();
    if (holdings == null || holdings.size() <= MAX_HOLDINGS) {
      return request;
    }
    List<MonteCarloEquityHolding> largest = holdings.stream()
        .sorted(Comparator.comparing(MonteCarloEquityHolding::valueBase).reversed())
        .limit(MAX_HOLDINGS)
        .toList();
    BigDecimal valueScale = scaleToTotal(holdings, largest, MonteCarloEquityHolding::valueBase);
    BigDecimal weightScale = scaleToTotal(holdings, largest, MonteCarloEquityHolding::weight);
    List<MonteCarloEquityHolding> scaled = largest.stream()
        .map(h -> new MonteCarloEquityHolding(
            h.symbol(),
            h.categoryCode(),
            h.valueBase().multiply(valueScale).setScale(2, RoundingMode.HALF_UP),
            h.weight().multiply(weightScale).setScale(6, RoundingMode.HALF_UP)))
        .toList();
    return new MonteCarloRequest(
        request.horizonYears(), request.startDate(), scaled, request.bondSeed(),
        request.startInvestedCapital(), request.monthlyDca(), request.dcaEquityShare(),
        request.taxMode(), request.belkaTaxRate(), request.realMode(), request.bondRollover(),
        request.cpiPct(), request.targetGoal(), request.etfReturnOverridePct(), request.seed(),
        request.baseCurrency());
  }

  // The service renormalizes weights, so dropping the smallest positions is enough
  public static List<PortfolioStatsRequestDto.Holding> cap(
      List<PortfolioStatsRequestDto.Holding> holdings) {
    if (holdings.size() <= MAX_HOLDINGS) {
      return holdings;
    }
    Comparator<PortfolioStatsRequestDto.Holding> bySize = Comparator
        .<PortfolioStatsRequestDto.Holding, BigDecimal>comparing(h -> orZero(h.value()))
        .thenComparing(h -> orZero(h.weight()));
    return holdings.stream().sorted(bySize.reversed()).limit(MAX_HOLDINGS).toList();
  }

  private static BigDecimal orZero(BigDecimal value) {
    return value != null ? value : BigDecimal.ZERO;
  }

  private static BigDecimal scaleToTotal(
      List<MonteCarloEquityHolding> all,
      List<MonteCarloEquityHolding> kept,
      Function<MonteCarloEquityHolding, BigDecimal> field) {
    BigDecimal total = all.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal keptTotal = kept.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    return keptTotal.signum() > 0
        ? total.divide(keptTotal, 10, RoundingMode.HALF_UP)
        : BigDecimal.ONE;
  }
}
