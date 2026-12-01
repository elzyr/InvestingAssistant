package pl.investassist.marketdata.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record PortfolioStatsResponseDto(
    BigDecimal weightedReturn,
    BigDecimal weightedVolatility,
    BigDecimal weightedTer,
    List<InstrumentMetric> instruments,
    List<String> symbols,
    Map<String, Map<String, BigDecimal>> correlationMatrix,
    Map<String, Map<String, BigDecimal>> covarianceMatrix) {

  public record InstrumentMetric(
      String symbol,
      BigDecimal weight,
      BigDecimal value,
      BigDecimal annualReturn,
      BigDecimal annualVolatility,
      BigDecimal ter,
      String currency) {}
}
