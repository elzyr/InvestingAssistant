package pl.investassist.marketdata.model;

import java.math.BigDecimal;
import java.util.List;

public record MonteCarloRequest(
    int horizonYears,
    String startDate,
    List<MonteCarloEquityHolding> equityHoldings,
    MonteCarloBondSeed bondSeed,
    BigDecimal startInvestedCapital,
    BigDecimal monthlyDca,
    double dcaEquityShare,
    String taxMode,
    BigDecimal belkaTaxRate,
    boolean realMode,
    boolean bondRollover,
    BigDecimal cpiPct,
    BigDecimal targetGoal,
    BigDecimal etfReturnOverridePct,
    Integer seed,
    String baseCurrency) {

  public MonteCarloRequest withEquityHoldings(List<MonteCarloEquityHolding> holdings) {
    return new MonteCarloRequest(
        horizonYears, startDate, holdings, bondSeed,
        startInvestedCapital, monthlyDca, dcaEquityShare,
        taxMode, belkaTaxRate, realMode, bondRollover,
        cpiPct, targetGoal, etfReturnOverridePct, seed, baseCurrency);
  }
}
