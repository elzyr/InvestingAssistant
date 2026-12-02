package pl.investassist.marketdata.model;

import java.math.BigDecimal;

public record MonteCarloEquityHolding(
    String symbol,
    String categoryCode,
    BigDecimal valueBase,
    BigDecimal weight) {}
