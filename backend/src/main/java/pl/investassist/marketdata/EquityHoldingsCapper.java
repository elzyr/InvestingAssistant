package pl.investassist.marketdata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.model.MonteCarloEquityHolding;
import pl.investassist.marketdata.model.MonteCarloRequest;

public final class EquityHoldingsCapper {

  public static final int MAX_HOLDINGS = 50;

  private EquityHoldingsCapper() {}

  public static MonteCarloRequest cap(MonteCarloRequest request) {
    List<MonteCarloEquityHolding> holdings = request.equityHoldings();
    if (holdings == null || holdings.size() <= MAX_HOLDINGS) {
      return request;
    }
    List<MonteCarloEquityHolding> largest = holdings.stream()
        .sorted(Comparator.comparing((MonteCarloEquityHolding h) -> orZero(h.valueBase())).reversed())
        .limit(MAX_HOLDINGS)
        .toList();
    BigDecimal valueScale = scaleToTotal(holdings, largest, h -> orZero(h.valueBase()));
    BigDecimal weightScale = scaleToTotal(holdings, largest, h -> orZero(h.weight()));
    List<MonteCarloEquityHolding> scaled = largest.stream()
        .map(h -> new MonteCarloEquityHolding(
            h.symbol(),
            h.categoryCode(),
            orZero(h.valueBase()).multiply(valueScale).setScale(2, RoundingMode.HALF_UP),
            orZero(h.weight()).multiply(weightScale).setScale(6, RoundingMode.HALF_UP)))
        .toList();
    return request.withEquityHoldings(scaled);
  }

  public static List<PortfolioStatsRequestDto.Holding> cap(
      List<PortfolioStatsRequestDto.Holding> holdings) {
    if (holdings == null || holdings.size() <= MAX_HOLDINGS) {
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
