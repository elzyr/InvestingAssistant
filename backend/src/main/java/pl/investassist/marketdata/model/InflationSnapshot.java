package pl.investassist.marketdata.model;

import java.math.BigDecimal;
import java.util.Map;

public record InflationSnapshot(
    BigDecimal currentCpi,
    Map<Integer, Map<Integer, BigDecimal>> monthlyByYear) {}
