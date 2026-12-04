package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;

public record MarketSnapshot(
    Map<UUID, Instrument> instruments,
    Map<String, MarketQuote> quotes,
    Map<String, PriceHistory> histories,
    Map<String, FxSeries> fxSeries,
    InflationSnapshot inflation,
    NavigableMap<LocalDate, BigDecimal> nbpReferenceRates,
    LocalDateTime now,
    boolean historyUnavailable) {

  public MarketSnapshot {
    instruments = instruments != null ? instruments : Map.of();
    quotes = quotes != null ? quotes : Map.of();
    histories = histories != null ? histories : Map.of();
    fxSeries = fxSeries != null ? fxSeries : Map.of();
    inflation = normalize(inflation);
    nbpReferenceRates = nbpReferenceRates != null ? nbpReferenceRates : new TreeMap<>();
    Objects.requireNonNull(now, "now");
  }

  private static final int CPI_FALLBACK_YEARS = 3;

  public static MarketSnapshot empty(LocalDateTime now) {
    return new MarketSnapshot(Map.of(), Map.of(), Map.of(), Map.of(), null, null, now, false);
  }

  public static String quoteKey(Instrument instrument, UUID fallbackId) {
    if (instrument != null && instrument.getSymbol() != null && !instrument.getSymbol().isBlank()) {
      return instrument.getSymbol().trim().toUpperCase(Locale.ROOT);
    }
    return fallbackId != null ? fallbackId.toString() : "";
  }

  LocalDate today() {
    return now.toLocalDate();
  }

  BigDecimal fxRate(String from, String to, LocalDate date, boolean allowSpot) {
    String fromCode = Currency.normalizeCode(from, null);
    String toCode = Currency.normalizeCode(to, null);
    if (fromCode == null || toCode == null) {
      return null;
    }
    if (fromCode.equalsIgnoreCase(toCode)) {
      return BigDecimal.ONE;
    }
    BigDecimal direct = positiveRate(fxSeries.get(fromCode + ":" + toCode), date, allowSpot);
    if (direct != null) {
      return direct;
    }
    BigDecimal inverse = positiveRate(fxSeries.get(toCode + ":" + fromCode), date, allowSpot);
    return inverse != null ? BigDecimal.ONE.divide(inverse, 8, RoundingMode.HALF_UP) : null;
  }

  BigDecimal requireFxRate(String from, String to, LocalDate date, boolean allowSpot) {
    BigDecimal rate = fxRate(from, to, date, allowSpot);
    if (rate == null || rate.signum() <= 0) {
      throw new MarketDataUnavailableException("Exchange rate unavailable for " + from + " -> " + to);
    }
    return rate;
  }

  BigDecimal monthlyCpi(int year, int month) {
    Map<Integer, BigDecimal> byMonth = inflation.monthlyByYear().get(year);
    return byMonth != null ? byMonth.get(month) : null;
  }

  BigDecimal nbpRateOnOrBefore(LocalDate date) {
    Map.Entry<LocalDate, BigDecimal> entry = nbpReferenceRates.floorEntry(date);
    return entry != null ? entry.getValue() : null;
  }

  /** CPI for a report month; falls back to the latest published month when it is missing. */
  BigDecimal reportCpi(int year, int month) {
    BigDecimal exact = monthlyCpi(year, month);
    if (exact != null) {
      return exact;
    }
    for (int candidateYear = year; candidateYear >= year - CPI_FALLBACK_YEARS; candidateYear--) {
      Map<Integer, BigDecimal> months = inflation.monthlyByYear().get(candidateYear);
      if (months == null || months.isEmpty()) {
        continue;
      }
      int lastMonth = candidateYear == year ? month : 12;
      for (int candidateMonth = lastMonth; candidateMonth >= 1; candidateMonth--) {
        BigDecimal candidate = months.get(candidateMonth);
        if (candidate != null) {
          return candidate;
        }
      }
    }
    return inflation.currentCpi();
  }

  private static BigDecimal positiveRate(FxSeries series, LocalDate date, boolean allowSpot) {
    if (series == null) {
      return null;
    }
    BigDecimal rate = series.resolveRate(date, allowSpot);
    return rate != null && rate.signum() > 0 ? rate : null;
  }

  private static InflationSnapshot normalize(InflationSnapshot inflation) {
    if (inflation == null) {
      return new InflationSnapshot(null, Map.of());
    }
    return inflation.monthlyByYear() != null
        ? inflation
        : new InflationSnapshot(inflation.currentCpi(), Map.of());
  }
}
