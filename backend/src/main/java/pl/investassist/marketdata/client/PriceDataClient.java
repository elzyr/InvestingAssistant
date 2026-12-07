package pl.investassist.marketdata.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.config.CacheConfig;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.model.ExternalInstrument;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.marketdata.port.PriceDataPort;

@Component
public class PriceDataClient implements PriceDataPort {

  private static final Logger log = LoggerFactory.getLogger(PriceDataClient.class);
  private static final int MAX_SYMBOLS_PER_BATCH = 100;
  private static final ParameterizedTypeReference<Map<String, RawQuoteDto>> QUOTES_TYPE =
      new ParameterizedTypeReference<>() {};
  private static final ParameterizedTypeReference<Map<String, RawHistoryDto>> HISTORY_TYPE =
      new ParameterizedTypeReference<>() {};

  private final MarketDataHttpClient http;

  public PriceDataClient(MarketDataHttpClient http) {
    this.http = http;
  }

  @Override
  @Cacheable(
      cacheNames = CacheConfig.CACHE_INSTRUMENT_SEARCH,
      key = "#query.trim().toLowerCase(T(java.util.Locale).ROOT)",
      condition = "#query != null && !#query.isBlank()",
      unless = "#result == null || #result.isEmpty()")
  public List<ExternalInstrument> searchInstruments(String query) {
    if (query == null || query.isBlank()) {
      return List.of();
    }
    try {
      ExternalInstrument[] results = MarketDataHttpClient.withRetry(() -> http.standard().get()
          .uri("/api/prices/search?query={query}", query.trim())
          .retrieve()
          .body(ExternalInstrument[].class));
      if (results == null) {
        return List.of();
      }
      return Arrays.stream(results)
          .filter(r -> r != null && r.symbol() != null && !r.symbol().isBlank())
          .collect(Collectors.toCollection(ArrayList::new));
    } catch (Exception e) {
      log.warn("External instrument search failed for query='{}': {}", query, e.getMessage());
      return List.of();
    }
  }

  @Override
  public MarketQuoteResponse getQuote(String symbol) {
    if (symbol == null || symbol.isBlank()) {
      throw new IllegalArgumentException("error.bad_request");
    }
    String normalized = symbol.trim().toUpperCase(Locale.ROOT);
    try {
      return http.executeStandard(
          () -> http.standard().get().uri("/api/prices/{symbol}", normalized).retrieve().body(MarketQuoteResponse.class),
          "Quote fetch for " + normalized);
    } catch (MarketDataUnavailableException e) {
      if (e.getCause() instanceof HttpClientErrorException.NotFound) {
        throw new ResourceNotFoundException("error.resource_not_found");
      }
      throw e;
    }
  }

  @Override
  public Map<String, MarketQuote> getBatchQuotes(Collection<String> symbols) {
    List<String> cleanSymbols = normalizeSymbols(symbols);
    if (cleanSymbols.isEmpty()) {
      return Map.of();
    }
    Map<String, RawQuoteDto> raw = http.postChunked(
        "/api/prices/batch",
        cleanSymbols,
        MAX_SYMBOLS_PER_BATCH,
        chunk -> Map.of("symbols", chunk),
        QUOTES_TYPE,
        "Batch quotes fetch");

    Map<String, MarketQuote> result = new LinkedHashMap<>();
    raw.forEach((key, dto) -> {
      String symbol = key.toUpperCase(Locale.ROOT);
      result.put(symbol, toMarketQuote(symbol, dto));
    });
    return result;
  }

  @Override
  public Map<String, PriceHistory> getBatchHistory(Collection<String> symbols, LocalDate startDate) {
    if (startDate == null) {
      throw new IllegalArgumentException("error.bad_request");
    }
    List<String> cleanSymbols = normalizeSymbols(symbols);
    if (cleanSymbols.isEmpty()) {
      return Map.of();
    }
    String start = startDate.toString();
    Map<String, RawHistoryDto> raw = http.postChunked(
        "/api/prices/history/batch",
        cleanSymbols,
        MAX_SYMBOLS_PER_BATCH,
        chunk -> new HistoryBatchRequest(chunk, "1d", start),
        HISTORY_TYPE,
        "Batch history fetch");

    Map<String, PriceHistory> result = new LinkedHashMap<>();
    raw.forEach((key, dto) -> {
      String symbol = key.toUpperCase(Locale.ROOT);
      PriceHistory history = toPriceHistory(symbol, dto);
      if (history != null) {
        result.put(symbol, history);
      }
    });
    return result;
  }

  private static MarketQuote toMarketQuote(String symbol, RawQuoteDto dto) {
    String currency = dto != null ? Currency.normalizeCode(dto.currency(), null) : null;
    if (dto == null
        || Boolean.TRUE.equals(dto.isUnavailable())
        || dto.price() == null
        || currency == null) {
      return new MarketQuote(symbol, null, null, null, true);
    }
    boolean stale = "db_fallback".equals(dto.source());
    return new MarketQuote(
        symbol,
        dto.price(),
        stale ? null : dto.previousClose(),
        currency,
        false,
        stale,
        MarketDataHttpClient.parseLocalDateOrNull(dto.previousCloseDate()));
  }

  private static PriceHistory toPriceHistory(String symbol, RawHistoryDto dto) {
    if (dto == null || dto.history() == null) {
      return null;
    }
    String currency = Currency.normalizeCode(dto.currency(), null);
    if (currency == null) {
      return null;
    }
    NavigableMap<LocalDate, BigDecimal> closes = new TreeMap<>();
    for (RawHistoryPointDto point : dto.history()) {
      if (point == null) {
        continue;
      }
      LocalDate date = MarketDataHttpClient.parseLocalDateOrNull(point.date());
      if (point.close() != null && date != null) {
        closes.put(date, point.close());
      }
    }
    return new PriceHistory(symbol, currency, closes);
  }

  private static List<String> normalizeSymbols(Collection<String> symbols) {
    if (symbols == null || symbols.isEmpty()) {
      return List.of();
    }
    Set<String> normalized = new LinkedHashSet<>();
    for (String raw : symbols) {
      if (raw != null && !raw.isBlank()) {
        normalized.add(raw.trim().toUpperCase(Locale.ROOT));
      }
    }
    return List.copyOf(normalized);
  }

  private record HistoryBatchRequest(
      List<String> symbols,
      String interval,
      @JsonProperty("start_date") String startDate) {}

  private record RawQuoteDto(
      BigDecimal price,
      BigDecimal previousClose,
      String currency,
      Boolean isUnavailable,
      String source,
      String previousCloseDate) {}

  private record RawHistoryPointDto(String date, BigDecimal close) {}

  private record RawHistoryDto(String currency, List<RawHistoryPointDto> history) {}
}
