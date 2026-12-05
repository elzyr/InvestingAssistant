package pl.investassist.portfolio.valuation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class TaxPolicyLossReliefTest {

  private static final List<TaxPolicy.Disposal> LOSS = List.of(
      new TaxPolicy.Disposal(LocalDateTime.of(2026, 3, 1, 12, 0), new BigDecimal("-10000"), false));

  private static BigDecimal openTax(
      List<TaxPolicy.Disposal> disposals,
      String grossValue,
      String costBase,
      String bondTaxableGain,
      String bondNetGain,
      int liquidationYear) {
    return TaxPolicy.portfolioTax(
            disposals,
            List.of(),
            new TaxPolicy.OpenGains(
                new BigDecimal(grossValue),
                new BigDecimal(costBase),
                new BigDecimal(bondTaxableGain),
                new BigDecimal(bondNetGain)),
            liquidationYear)
        .hypotheticalOpenTax();
  }

  private static BigDecimal openTax(int liquidationYear, String bondGain) {
    return openTax(LOSS, "60000", "50000", bondGain, bondGain, liquidationYear);
  }

  @Test
  void realizedLossesReduceHypotheticalTaxOnOpenCapitalGainsOnly() {
    assertThat(openTax(2026, "0")).isEqualByComparingTo("0");
    assertThat(openTax(2027, "0")).isEqualByComparingTo("950");
    assertThat(openTax(2032, "0")).isEqualByComparingTo("1900");
    assertThat(openTax(2026, "4000")).isEqualByComparingTo("760");
  }

  @Test
  void openEquityLossDoesNotOffsetOpenBondGain() {
    BigDecimal tax = openTax(List.of(), "20000", "20000", "1000", "1000", 2026);

    assertThat(tax).isEqualByComparingTo("190");
  }

  @Test
  void openBondLossDoesNotOffsetOtherOpenBondOrEquityGains() {
    BigDecimal tax = openTax(List.of(), "42500", "40000", "1000", "500", 2026);

    assertThat(tax).isEqualByComparingTo("570");
  }
}
