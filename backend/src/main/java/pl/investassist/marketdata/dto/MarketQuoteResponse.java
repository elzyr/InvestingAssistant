package pl.investassist.marketdata.dto;

import java.math.BigDecimal;

public record MarketQuoteResponse(
    String symbol,
    BigDecimal price,
    BigDecimal previousClose,
    BigDecimal change,
    BigDecimal changePercent,
    String currency,
    String source,
    Boolean isUnavailable) {}
