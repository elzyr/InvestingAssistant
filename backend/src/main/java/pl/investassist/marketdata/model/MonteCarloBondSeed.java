package pl.investassist.marketdata.model;

import java.math.BigDecimal;

public record MonteCarloBondSeed(
    BigDecimal startFixedValue,
    BigDecimal startIndexedValue,
    BigDecimal fixedRatePct,
    BigDecimal indexedRatePct,
    Integer avgRemainingMonths,
    Integer avgTermMonths) {}
