package pl.investassist.marketdata.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.NavigableMap;

public record FxSeries(
    String fromCurrency,
    String toCurrency,
    BigDecimal spotRate,
    NavigableMap<LocalDate, BigDecimal> dailyRates) {

  public BigDecimal resolveRate(LocalDate date, boolean allowSpotFallback) {
    if (fromCurrency != null && fromCurrency.equalsIgnoreCase(toCurrency)) {
      return BigDecimal.ONE;
    }
    BigDecimal fallback = allowSpotFallback ? spotRate : null;
    if (dailyRates == null || date == null) {
      return fallback;
    }
    Map.Entry<LocalDate, BigDecimal> floor = dailyRates.floorEntry(date);
    return floor != null && floor.getValue() != null ? floor.getValue() : fallback;
  }
}
