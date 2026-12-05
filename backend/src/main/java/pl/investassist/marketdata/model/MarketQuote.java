package pl.investassist.marketdata.model;

import java.math.BigDecimal;

public record MarketQuote(
    String symbol,
    BigDecimal price,
    BigDecimal previousClose,
    String currency,
    boolean unavailable,
    boolean stale) {
  public MarketQuote(
      String symbol,
      BigDecimal price,
      BigDecimal previousClose,
      String currency,
      boolean unavailable) {
    this(symbol, price, previousClose, currency, unavailable, false);
  }
}
