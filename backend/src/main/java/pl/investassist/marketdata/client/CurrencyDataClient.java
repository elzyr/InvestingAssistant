package pl.investassist.marketdata.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import pl.investassist.common.enums.Currency;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.port.CurrencyDataPort;

@Component
public class CurrencyDataClient implements CurrencyDataPort {

  private static final int MAX_FX_PAIRS_PER_BATCH = 50;
  private static final ParameterizedTypeReference<Map<String, RawFxHistoryDto>> FX_HISTORY_TYPE =
      new ParameterizedTypeReference<>() {};
  private static final ParameterizedTypeReference<List<RawNbpRefRateDto>> NBP_RATES_TYPE =
      new ParameterizedTypeReference<>() {};

  private final MarketDataHttpClient http;

  public CurrencyDataClient(MarketDataHttpClient http) {
    this.http = http;
  }

  @Override
  @Cacheable(
      cacheResolver = "fxCacheResolver",
      key = "#from + '-' + #to + '-' + (#date != null ? #date : 'spot')",
      condition = "#from != null && #to != null && !#from.equals(#to)",
      unless = "#result == null")
  public BigDecimal getExchangeRate(Currency from, Currency to, LocalDate date) {
    return fetchCurrencyRate("/api/currencies/rate", from, to, date);
  }

  @Override
  @Cacheable(
      cacheResolver = "fxCacheResolver",
      key = "'nbp-tax:' + #from + '-' + #to + '-' + #eventDate",
      condition = "#from != null && #to != null && #eventDate != null && !#from.equals(#to)",
      unless = "#result == null")
  public BigDecimal getNbpTaxRate(Currency from, Currency to, LocalDate eventDate) {
    if (eventDate == null) {
      throw new IllegalArgumentException("error.bad_request");
    }
    return fetchCurrencyRate("/api/currencies/nbp-tax-rate", from, to, eventDate);
  }

  @Override
  public Map<String, FxSeries> getBatchFxHistory(
      Collection<CurrencyPair> pairs, LocalDate startDate, LocalDate endDate) {
    if (startDate == null) {
      throw new IllegalArgumentException("error.bad_request");
    }
    if (pairs == null || pairs.isEmpty()) {
      return Map.of();
    }
    Map<String, FxSeries> result = new LinkedHashMap<>();
    List<FxPairPayload> remotePairs = collectRemotePairs(pairs, result);
    if (remotePairs.isEmpty()) {
      return result;
    }

    String effectiveStart = startDate.toString();
    String effectiveEnd = endDate != null ? endDate.toString() : null;
    Map<String, RawFxHistoryDto> raw = http.postChunked(
        "/api/currencies/history/batch",
        remotePairs,
        MAX_FX_PAIRS_PER_BATCH,
        chunk -> new FxHistoryBatchRequest(chunk, effectiveStart, effectiveEnd),
        FX_HISTORY_TYPE,
        "Batch FX history fetch");

    raw.forEach((key, dto) -> {
      if (dto != null) {
        result.put(key.trim().toUpperCase(Locale.ROOT), toFxSeries(dto));
      }
    });
    return result;
  }

  @Override
  public NavigableMap<LocalDate, BigDecimal> getNbpReferenceRates() {
    List<RawNbpRefRateDto> rows = http.getLong("/api/currencies/nbp-reference-rates", NBP_RATES_TYPE, "NBP reference rates fetch");
    NavigableMap<LocalDate, BigDecimal> rates = new TreeMap<>();
    if (rows == null) {
      return rates;
    }
    for (RawNbpRefRateDto row : rows) {
      LocalDate date = row != null ? MarketDataHttpClient.parseLocalDateOrNull(row.effectiveFrom()) : null;
      if (date != null && row.rate() != null) {
        rates.put(date, row.rate());
      }
    }
    return rates;
  }

  private BigDecimal fetchCurrencyRate(String path, Currency from, Currency to, LocalDate date) {
    if (from == null || to == null) {
      throw new IllegalArgumentException("error.bad_request");
    }
    if (from.equals(to)) {
      return BigDecimal.ONE;
    }
    ExchangeRateResponse response = http.executeStandard(
        () -> http.standard().get()
            .uri(uriBuilder -> uriBuilder
                .path(path)
                .queryParam("from_currency", from.name())
                .queryParam("to_currency", to.name())
                .queryParamIfPresent("date", Optional.ofNullable(date))
                .build())
            .retrieve()
            .body(ExchangeRateResponse.class),
        "Exchange rate fetch");
    if (response.rate() == null) {
      throw new pl.investassist.marketdata.exception.MarketDataUnavailableException(
          MarketDataHttpClient.UNAVAILABLE_KEY);
    }
    return response.rate();
  }

  private static List<FxPairPayload> collectRemotePairs(
      Collection<CurrencyPair> pairs, Map<String, FxSeries> identityOut) {
    List<FxPairPayload> remote = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (CurrencyPair pair : pairs) {
      if (pair == null || pair.from() == null || pair.to() == null) {
        continue;
      }
      String from = pair.from().toUpperCase(Locale.ROOT);
      String to = pair.to().toUpperCase(Locale.ROOT);
      String key = from + ":" + to;
      if (from.equals(to)) {
        identityOut.putIfAbsent(key, new FxSeries(from, to, BigDecimal.ONE, new TreeMap<>()));
      } else if (seen.add(key)) {
        remote.add(new FxPairPayload(from, to));
      }
    }
    return remote;
  }

  private static FxSeries toFxSeries(RawFxHistoryDto dto) {
    NavigableMap<LocalDate, BigDecimal> daily = new TreeMap<>();
    if (dto.rates() != null) {
      dto.rates().forEach((rawDate, rate) -> {
        LocalDate date = MarketDataHttpClient.parseLocalDateOrNull(rawDate);
        if (date != null && rate != null) {
          daily.put(date, rate);
        }
      });
    }
    String from = dto.from() != null ? dto.from().trim().toUpperCase(Locale.ROOT) : "";
    String to = dto.to() != null ? dto.to().trim().toUpperCase(Locale.ROOT) : "";
    return new FxSeries(from, to, dto.spotRate(), daily);
  }

  private record FxPairPayload(
      @JsonProperty("from_currency") String from,
      @JsonProperty("to_currency") String to) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  private record FxHistoryBatchRequest(
      List<FxPairPayload> pairs,
      @JsonProperty("start_date") String startDate,
      @JsonProperty("end_date") String endDate) {}

  private record ExchangeRateResponse(BigDecimal rate) {}

  private record RawFxHistoryDto(
      String from, String to, BigDecimal spotRate, Map<String, BigDecimal> rates) {}

  private record RawNbpRefRateDto(String effectiveFrom, BigDecimal rate) {}
}
