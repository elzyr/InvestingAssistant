package pl.investassist.marketdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto.Holding;
import pl.investassist.marketdata.port.MarketDataPort.MonteCarloEquityHolding;
import pl.investassist.marketdata.port.MarketDataPort.MonteCarloRequest;

class EquityHoldingsCapperTest {

  @Test
  void capKeepsTotalEquityValueOfProjectionHoldings() {
    List<MonteCarloEquityHolding> holdings = IntStream.range(0, 51)
        .mapToObj(i -> new MonteCarloEquityHolding(
            "S" + i, "OTHER", new BigDecimal("100"), new BigDecimal("0.019608")))
        .toList();

    MonteCarloRequest capped = EquityHoldingsCapper.cap(request(holdings));

    assertThat(capped.equityHoldings()).hasSize(50);
    assertThat(capped.equityHoldings().getFirst().valueBase()).isEqualByComparingTo("102");
    assertThat(capped.baseCurrency()).isEqualTo("EUR");
  }

  @Test
  void capReturnsSameRequestWithinLimit() {
    MonteCarloRequest request = request(List.of());

    assertThat(EquityHoldingsCapper.cap(request)).isSameAs(request);
  }

  @Test
  void capKeepsLargestStatisticsHoldingsByValue() {
    List<Holding> holdings = IntStream.range(0, 52)
        .mapToObj(i -> new Holding("S" + i, BigDecimal.ZERO, i == 0 ? null : BigDecimal.valueOf(i)))
        .toList();

    assertThat(EquityHoldingsCapper.cap(holdings))
        .hasSize(50)
        .extracting(Holding::symbol)
        .startsWith("S51", "S50")
        .doesNotContain("S0", "S1");
  }

  private static MonteCarloRequest request(List<MonteCarloEquityHolding> holdings) {
    return new MonteCarloRequest(
        1, "2026-04-15", holdings, null, BigDecimal.ZERO, BigDecimal.ZERO, 0.5, "NETTO",
        new BigDecimal("0.19"), false, true, null, null, null, 42, "EUR");
  }
}
