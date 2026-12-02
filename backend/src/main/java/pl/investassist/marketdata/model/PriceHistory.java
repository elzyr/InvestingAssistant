package pl.investassist.marketdata.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.NavigableMap;

public record PriceHistory(String symbol, String currency, NavigableMap<LocalDate, BigDecimal> closesByDate) {

  public BigDecimal resolveCloseOnOrBefore(LocalDate date, BigDecimal fallback) {
    if (closesByDate == null || date == null) {
      return fallback;
    }
    Map.Entry<LocalDate, BigDecimal> entry = closesByDate.floorEntry(date);
    return entry != null ? entry.getValue() : fallback;
  }
}
