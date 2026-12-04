package pl.investassist.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.investassist.portfolio.valuation.ValuationEngine;
import pl.investassist.portfolio.valuation.ValuationEngine.ProjectionSeed;

class PortfolioProjectionDefaultsTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 1, 0, 0);

  @Test
  void monthlyDcaIsAverageContributionRoundedToHundreds() {
    LocalDateTime first = LocalDateTime.of(2026, 1, 1, 12, 0);

    assertThat(PortfolioProjectionService.defaultMonthlyDca(new BigDecimal("5000"), first, NOW))
        .isEqualByComparingTo("1000");
  }

  @Test
  void monthlyDcaFloorsElapsedTimeAtOneMonthAndHandlesEmptyInputs() {
    assertThat(PortfolioProjectionService.defaultMonthlyDca(
        new BigDecimal("5000"), NOW.minusDays(1), NOW)).isEqualByComparingTo("5000");
    assertThat(PortfolioProjectionService.defaultMonthlyDca(new BigDecimal("5000"), null, NOW))
        .isEqualByComparingTo("0");
    assertThat(PortfolioProjectionService.defaultMonthlyDca(
        BigDecimal.ZERO, NOW.minusDays(90), NOW)).isEqualByComparingTo("0");
  }

  @Test
  void equityShareMirrorsPortfolioMixOrDefaultsToHalf() {
    assertThat(PortfolioProjectionService.defaultDcaEquityShare(seed("1000", "250"))).isEqualTo(0.75);
    assertThat(PortfolioProjectionService.defaultDcaEquityShare(seed("0", "0"))).isEqualTo(0.5);
    assertThat(PortfolioProjectionService.defaultDcaEquityShare(seed("1000", "1000"))).isEqualTo(0.0);
  }

  private static ProjectionSeed seed(String total, String bonds) {
    return new ProjectionSeed(
        new BigDecimal(total),
        new BigDecimal(bonds),
        BigDecimal.ZERO,
        null,
        null,
        null,
        List.of(),
        new ValuationEngine.BondComposition(BigDecimal.ZERO, BigDecimal.ZERO, null, null));
  }
}
