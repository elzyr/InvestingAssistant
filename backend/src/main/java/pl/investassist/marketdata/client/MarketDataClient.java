package pl.investassist.marketdata.client;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import pl.investassist.common.enums.Currency;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.common.util.AsyncFutureUtils;
import pl.investassist.config.CacheConfig;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.port.MarketDataPort;

@Component
public class MarketDataClient implements MarketDataPort {

  private static final Logger log = LoggerFactory.getLogger(MarketDataClient.class);

  // Limits enforced by the market-data service
  private static final int MAX_SYMBOLS_PER_BATCH = 100;
  private static final int MAX_FX_PAIRS_PER_BATCH = 50;
  private static final long RETRY_DELAY_MILLIS = 250;
  private static final Set<Integer> RETRYABLE_STATUSES = Set.of(502, 503, 504);
  private static final String UNAVAILABLE_KEY = "error.market_data_unavailable";

  private final RestClient restClient;
  private final RestClient longTimeoutRestClient;

  @Autowired
  public MarketDataClient(
      @Value("${services.market-data-service.url}") String marketDataServiceUrl) {
    // Uvicorn drops request bodies on the HTTP/2 upgrade attempt
    HttpClient httpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(Duration.ofSeconds(15));

    // Stays below the 45s frontend request timeout
    JdkClientHttpRequestFactory longFactory = new JdkClientHttpRequestFactory(httpClient);
    longFactory.setReadTimeout(Duration.ofSeconds(40));

    this.restClient = RestClient.builder()
        .baseUrl(marketDataServiceUrl)
        .requestFactory(factory)
        .build();
    this.longTimeoutRestClient = RestClient.builder()
        .baseUrl(marketDataServiceUrl)
        .requestFactory(longFactory)
        .build();
  }

  MarketDataClient(RestClient restClient) {
    this.restClient = restClient;
    this.longTimeoutRestClient = restClient;
  }

  @Override
  @Cacheable(
      cacheResolver = "fxCacheResolver",
      key = "#from + '-' + #to + '-' + (#date != null ? #date : 'spot')",
      condition = "#from != null && #to != null && !#from.equals(#to)",
      unless = "#result == null")
  public BigDecimal getExchangeRate(Currency from, Currency to, LocalDate date) {
    if (from == null || to == null) {
      throw new MarketDataUnavailableException("Currency pair must not be null");
    }
    if (from.equals(to)) {
      return BigDecimal.ONE;
    }
    String uri = date != null
        ? String.format("/api/currencies/rate?from_currency=%s&to_currency=%s&date=%s", from.name(), to.name(), date)
        : String.format("/api/currencies/rate?from_currency=%s&to_currency=%s", from.name(), to.name());
    return fetchRateResponse(uri);
  }

  @Override
  @Cacheable(
      cacheResolver = "fxCacheResolver",
      key = "'nbp-tax:' + #from + '-' + #to + '-' + #eventDate",
      condition = "#from != null && #to != null && #eventDate != null && !#from.equals(#to)",
      unless = "#result == null")
  public BigDecimal getNbpTaxRate(Currency from, Currency to, LocalDate eventDate) {
    if (from == null || to == null || eventDate == null) {
      throw new MarketDataUnavailableException("Currency pair and event date must not be null");
    }
    if (from.equals(to)) {
      return BigDecimal.ONE;
    }
    String uri = String.format(
        "/api/currencies/nbp-tax-rate?from_currency=%s&to_currency=%s&date=%s",
        from.name(), to.name(), eventDate);
    return fetchRateResponse(uri);
  }

  private BigDecimal fetchRateResponse(String uri) {
    try {
      ExchangeRateResponse response = withRetry(
          () -> restClient.get().uri(uri).retrieve().body(ExchangeRateResponse.class));
      if (response == null || response.rate() == null) {
        throw new MarketDataUnavailableException(UNAVAILABLE_KEY);
      }
      return response.rate();
    } catch (MarketDataUnavailableException e) {
      throw e;
    } catch (Exception e) {
      throw unavailable("Exchange rate fetch", e);
    }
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
      ExternalInstrument[] results = withRetry(() -> restClient.get()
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
    try {
      MarketQuoteResponse quote = withRetry(() -> restClient.get()
          .uri("/api/prices/{symbol}", symbol)
          .retrieve()
          .body(MarketQuoteResponse.class));
      if (quote == null) {
        throw new MarketDataUnavailableException(UNAVAILABLE_KEY);
      }
      return quote;
    } catch (MarketDataUnavailableException e) {
      throw e;
    } catch (HttpClientErrorException.NotFound e) {
      throw new ResourceNotFoundException("error.resource_not_found");
    } catch (Exception e) {
      throw unavailable("Quote fetch for " + symbol, e);
    }
  }

  @Override
  public PortfolioStatsResponseDto getPortfolioStats(PortfolioStatsRequestDto request) {
    try {
      PortfolioStatsResponseDto stats = withRetry(() -> longTimeoutRestClient.post()
          .uri("/api/market/analytics/portfolio-stats")
          .contentType(MediaType.APPLICATION_JSON)
          .body(request)
          .retrieve()
          .body(PortfolioStatsResponseDto.class));
      if (stats == null) {
        throw new MarketDataUnavailableException(UNAVAILABLE_KEY);
      }
      return stats;
    } catch (MarketDataUnavailableException e) {
      throw e;
    } catch (HttpClientErrorException.BadRequest e) {
      throw rejected("Portfolio statistics", e);
    } catch (HttpClientErrorException e) {
      if (e.getStatusCode().value() == 422) {
        throw rejected("Portfolio statistics", e);
      }
      throw unavailable("Portfolio statistics", e);
    } catch (Exception e) {
      throw unavailable("Portfolio statistics", e);
    }
  }

  private <T> Map<String, T> postBatch(
      RestClient client,
      String uri,
      Map<String, ?> body,
      ParameterizedTypeReference<Map<String, T>> typeRef,
      String context) {
    try {
      Map<String, T> response = withRetry(() -> client.post()
          .uri(uri)
          .contentType(MediaType.APPLICATION_JSON)
          .body(body)
          .retrieve()
          .body(typeRef));
      return response != null ? response : Map.of();
    } catch (Exception e) {
      throw unavailable(context, e);
    }
  }

  private static MarketDataUnavailableException unavailable(String context, Exception cause) {
    log.warn("{} failed: {}", context, cause.getMessage());
    return new MarketDataUnavailableException(UNAVAILABLE_KEY, cause);
  }

  private static IllegalArgumentException rejected(String context, Exception cause) {
    log.warn("{} rejected: {}", context, cause.getMessage());
    return new IllegalArgumentException("error.bad_request", cause);
  }

  private static <T> T withRetry(Supplier<T> request) {
    try {
      return request.get();
    } catch (ResourceAccessException e) {
      // Repeating a read timeout would outlast the caller
      if (e.getCause() instanceof HttpTimeoutException
          && !(e.getCause() instanceof HttpConnectTimeoutException)) {
        throw e;
      }
      pauseBeforeRetry(e);
    } catch (HttpServerErrorException e) {
      if (!RETRYABLE_STATUSES.contains(e.getStatusCode().value())) {
        throw e;
      }
      pauseBeforeRetry(e);
    }
    return request.get();
  }

  private static void pauseBeforeRetry(RuntimeException failure) {
    try {
      Thread.sleep(RETRY_DELAY_MILLIS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw failure;
    }
  }

  private static <T> List<List<T>> chunks(List<T> items, int size) {
    List<List<T>> out = new ArrayList<>();
    for (int from = 0; from < items.size(); from += size) {
      out.add(items.subList(from, Math.min(from + size, items.size())));
    }
    return out;
  }

  private static boolean isSubunitGbp(String rawCurrency, String normalizedCurrency) {
    return "GBX".equals(normalizedCurrency)
        || (rawCurrency != null && "GBp".equals(rawCurrency.trim()));
  }

  private static LocalDate parseLocalDateOrNull(String raw) {
    if (raw == null || raw.length() < 10) {
      return null;
    }
    try {
      return LocalDate.parse(raw.substring(0, 10));
    } catch (DateTimeParseException e) {
      log.debug("Skipping malformed date '{}': {}", raw, e.getMessage());
      return null;
    }
  }

  @Override
  public Map<String, MarketQuote> getBatchQuotes(Collection<String> symbols) {
    List<String> cleanSymbols = normalizeSymbols(symbols);
    if (cleanSymbols.isEmpty()) {
      return Map.of();
    }
    Map<String, RawQuoteDto> response = new LinkedHashMap<>();
    for (List<String> chunk : chunks(cleanSymbols, MAX_SYMBOLS_PER_BATCH)) {
      response.putAll(postBatch(
          longTimeoutRestClient,
          "/api/prices/batch",
          Map.of("symbols", chunk),
          new ParameterizedTypeReference<Map<String, RawQuoteDto>>() {},
          "Batch quotes fetch for " + chunk));
    }
    Map<String, MarketQuote> out = new LinkedHashMap<>();
    for (Map.Entry<String, RawQuoteDto> entry : response.entrySet()) {
      RawQuoteDto dto = entry.getValue();
      String sym = entry.getKey().toUpperCase(Locale.ROOT);
      String rawCur = dto != null ? dto.currency() : null;
      String cur = Currency.normalizeCode(rawCur, null);
      if (dto == null
          || Boolean.TRUE.equals(dto.isUnavailable())
          || dto.price() == null
          || cur == null
          || isSubunitGbp(rawCur, cur)) {
        out.put(sym, new MarketQuote(sym, null, null, null, true));
        continue;
      }
      // A database fallback is the last known close, not a live quote
      boolean stale = "db_fallback".equals(dto.source());
      out.put(sym, new MarketQuote(
          sym, dto.price(), stale ? null : dto.previousClose(), cur, false, stale));
    }
    return out;
  }

  @Override
  public Map<String, PriceHistory> getBatchHistory(Collection<String> symbols, LocalDate startDate) {
    List<String> cleanSymbols = normalizeSymbols(symbols);
    if (cleanSymbols.isEmpty()) {
      return Map.of();
    }
    Map<String, RawHistoryDto> response = new LinkedHashMap<>();
    for (List<String> chunk : chunks(cleanSymbols, MAX_SYMBOLS_PER_BATCH)) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("symbols", chunk);
      body.put("interval", "1d");
      if (startDate != null) {
        body.put("start_date", startDate.toString());
      } else {
        body.put("period", "1y");
      }
      response.putAll(postBatch(
          longTimeoutRestClient,
          "/api/prices/history/batch",
          body,
          new ParameterizedTypeReference<Map<String, RawHistoryDto>>() {},
          "Batch history fetch for " + chunk));
    }
    Map<String, PriceHistory> out = new LinkedHashMap<>();
    for (Map.Entry<String, RawHistoryDto> entry : response.entrySet()) {
      RawHistoryDto dto = entry.getValue();
      if (dto == null || dto.history() == null) {
        continue;
      }
      String sym = entry.getKey().toUpperCase(Locale.ROOT);
      String cur = Currency.normalizeCode(dto.currency(), null);
      if (cur == null || isSubunitGbp(dto.currency(), cur)) {
        continue;
      }
      List<PricePoint> points = new ArrayList<>(dto.history().size());
      for (RawHistoryPointDto p : dto.history()) {
        if (p == null) {
          continue;
        }
        BigDecimal close = p.close() != null ? p.close() : p.closePrice();
        LocalDate parsedDate = parseLocalDateOrNull(p.date());
        if (close != null && parsedDate != null) {
          points.add(new PricePoint(parsedDate, close));
        }
      }
      out.put(sym, new PriceHistory(sym, cur, points));
    }
    return out;
  }

  @Override
  public Map<String, FxSeries> getBatchFxHistory(
      Collection<CurrencyPair> pairs, LocalDate startDate, LocalDate endDate) {
    if (pairs == null || pairs.isEmpty()) {
      return Map.of();
    }
    List<Map<String, String>> reqPairs = new ArrayList<>();
    Map<String, CurrencyPair> distinct = new LinkedHashMap<>();
    for (CurrencyPair pair : pairs) {
      if (pair == null || pair.from() == null || pair.to() == null) {
        continue;
      }
      String from = pair.from().toUpperCase(Locale.ROOT);
      String to = pair.to().toUpperCase(Locale.ROOT);
      CurrencyPair normalized = new CurrencyPair(from, to);
      if (from.equals(to)) {
        distinct.putIfAbsent(normalized.key(), normalized);
        continue;
      }
      if (distinct.putIfAbsent(normalized.key(), normalized) == null) {
        reqPairs.add(Map.of("from_currency", from, "to_currency", to));
      }
    }

    Map<String, FxSeries> out = new LinkedHashMap<>();
    for (CurrencyPair p : distinct.values()) {
      if (p.from().equals(p.to())) {
        out.put(p.key(), new FxSeries(p.from(), p.to(), BigDecimal.ONE, new TreeMap<>()));
      }
    }
    if (reqPairs.isEmpty()) {
      return out;
    }

    Map<String, RawFxHistoryDto> response = new LinkedHashMap<>();
    for (List<Map<String, String>> chunk : chunks(reqPairs, MAX_FX_PAIRS_PER_BATCH)) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("pairs", chunk);
      body.put("start_date", (startDate != null ? startDate : LocalDate.now(ZoneId.of("Europe/Warsaw")).minusYears(1)).toString());
      if (endDate != null) {
        body.put("end_date", endDate.toString());
      }
      response.putAll(postBatch(
          longTimeoutRestClient,
          "/api/currencies/history/batch",
          body,
          new ParameterizedTypeReference<Map<String, RawFxHistoryDto>>() {},
          "Batch FX history fetch"));
    }
    for (Map.Entry<String, RawFxHistoryDto> entry : response.entrySet()) {
      RawFxHistoryDto dto = entry.getValue();
      if (dto == null) {
        continue;
      }
      NavigableMap<LocalDate, BigDecimal> daily = new TreeMap<>();
      if (dto.rates() != null) {
        for (Map.Entry<String, BigDecimal> r : dto.rates().entrySet()) {
          LocalDate parsedDate = parseLocalDateOrNull(r.getKey());
          if (parsedDate != null && r.getValue() != null) {
            daily.put(parsedDate, r.getValue());
          }
        }
      }
      String from = dto.from() != null ? dto.from().trim().toUpperCase(Locale.ROOT) : "";
      String to = dto.to() != null ? dto.to().trim().toUpperCase(Locale.ROOT) : "";
      String pairKey = (!from.isEmpty() && !to.isEmpty())
          ? from + ":" + to
          : entry.getKey().trim().toUpperCase(Locale.ROOT);
      out.put(pairKey, new FxSeries(from, to, dto.spotRate(), daily));
    }
    return out;
  }

  @Override
  public BigDecimal getCurrentCpi() {
    try {
      RawInflationDto cpiDto = withRetry(() -> longTimeoutRestClient.get()
          .uri("/api/market/inflation")
          .retrieve()
          .body(RawInflationDto.class));
      return cpiDto != null ? cpiDto.currentCpi() : null;
    } catch (Exception e) {
      throw unavailable("Current CPI fetch", e);
    }
  }

  private Map<Integer, Map<Integer, BigDecimal>> getMonthlyInflation() {
    Map<Integer, Map<Integer, BigDecimal>> byYear = new HashMap<>();
    try {
      List<RawMonthlyCpiDto> monthlyList = withRetry(() -> longTimeoutRestClient.get()
          .uri("/api/market/inflation/monthly")
          .retrieve()
          .body(new ParameterizedTypeReference<List<RawMonthlyCpiDto>>() {}));
      if (monthlyList != null) {
        for (RawMonthlyCpiDto m : monthlyList) {
          if (m != null && m.rate() != null) {
            byYear.computeIfAbsent(m.year(), ignored -> new HashMap<>()).put(m.month(), m.rate());
          }
        }
      }
      return byYear;
    } catch (Exception e) {
      throw unavailable("Monthly CPI fetch", e);
    }
  }

  @Override
  public InflationSnapshot getInflation() {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      CompletableFuture<BigDecimal> cpiFuture = CompletableFuture.supplyAsync(this::getCurrentCpi, executor);
      CompletableFuture<Map<Integer, Map<Integer, BigDecimal>>> monthlyFuture =
          CompletableFuture.supplyAsync(this::getMonthlyInflation, executor);
      return new InflationSnapshot(
          AsyncFutureUtils.joinUnwrapping(cpiFuture),
          AsyncFutureUtils.joinUnwrapping(monthlyFuture));
    }
  }

  private static List<String> normalizeSymbols(Collection<String> symbols) {
    if (symbols == null || symbols.isEmpty()) {
      return List.of();
    }
    Set<String> out = new LinkedHashSet<>();
    for (String raw : symbols) {
      if (raw != null && !raw.isBlank()) {
        out.add(raw.trim().toUpperCase(Locale.ROOT));
      }
    }
    return List.copyOf(out);
  }

  private record ExchangeRateResponse(Currency from, Currency to, BigDecimal rate) {}

  private record RawQuoteDto(
      String symbol,
      BigDecimal price,
      BigDecimal previousClose,
      String currency,
      Boolean isUnavailable,
      String source) {}

  private record RawHistoryPointDto(String date, BigDecimal close, BigDecimal closePrice) {}

  private record RawHistoryDto(String symbol, String currency, List<RawHistoryPointDto> history) {}

  private record RawFxHistoryDto(
      String from, String to, BigDecimal spotRate, Map<String, BigDecimal> rates) {}

  @Override
  public java.util.NavigableMap<LocalDate, BigDecimal> getNbpReferenceRates() {
    try {
      List<RawNbpRefRateDto> rows = withRetry(() -> longTimeoutRestClient
          .get()
          .uri("/api/currencies/nbp-reference-rates")
          .retrieve()
          .body(new ParameterizedTypeReference<List<RawNbpRefRateDto>>() {}));
      java.util.NavigableMap<LocalDate, BigDecimal> result = new java.util.TreeMap<>();
      if (rows != null) {
        for (RawNbpRefRateDto row : rows) {
          LocalDate effectiveFrom = row != null ? parseLocalDateOrNull(row.effectiveFrom()) : null;
          if (effectiveFrom != null && row.rate() != null) {
            result.put(effectiveFrom, row.rate());
          }
        }
      }
      return result;
    } catch (Exception e) {
      throw unavailable("NBP reference rates fetch", e);
    }
  }

  @Override
  public pl.investassist.portfolio.dto.response.ProjectionResponse runMonteCarlo(MonteCarloRequest request) {
    try {
      return longTimeoutRestClient
          .post()
          .uri("/api/market/analytics/monte-carlo")
          .body(request)
          .retrieve()
          .body(pl.investassist.portfolio.dto.response.ProjectionResponse.class);
    } catch (Exception e) {
      throw unavailable("Monte Carlo projection", e);
    }
  }

  private record RawInflationDto(BigDecimal currentCpi) {}

  private record RawMonthlyCpiDto(int year, int month, BigDecimal rate) {}

  private record RawNbpRefRateDto(String effectiveFrom, BigDecimal rate) {}
}
