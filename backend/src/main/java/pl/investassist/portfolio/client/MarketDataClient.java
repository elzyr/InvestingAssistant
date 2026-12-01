package pl.investassist.portfolio.client;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;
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
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.enums.InstrumentType;
import pl.investassist.common.exception.MarketDataUnavailableException;
import pl.investassist.common.util.AsyncFutureUtils;
import pl.investassist.config.CacheConfig;
import pl.investassist.instrument.dto.InstrumentResponse;
import pl.investassist.portfolio.port.MarketDataPort;

@Component
public class MarketDataClient implements MarketDataPort {

  private static final Logger log = LoggerFactory.getLogger(MarketDataClient.class);

  // Limits enforced by the market-data service
  private static final int MAX_SYMBOLS_PER_BATCH = 100;
  private static final int MAX_FX_PAIRS_PER_BATCH = 50;
  private static final int MAX_PROJECTION_HOLDINGS = 50;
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
        throw new MarketDataUnavailableException("Failed to fetch exchange rate");
      }
      return response.rate();
    } catch (MarketDataUnavailableException e) {
      throw e;
    } catch (Exception e) {
      throw new MarketDataUnavailableException("Market data service is not available", e);
    }
  }

  @Override
  @Cacheable(
      cacheNames = CacheConfig.CACHE_INSTRUMENT_SEARCH,
      key = "#query.trim().toLowerCase(T(java.util.Locale).ROOT)",
      condition = "#query != null && !#query.isBlank()",
      unless = "#result == null || #result.isEmpty()")
  public List<InstrumentResponse> searchInstruments(String query) {
    if (query == null || query.isBlank()) {
      return List.of();
    }
    try {
      ExternalInstrumentDto[] results = withRetry(() -> restClient.get()
          .uri("/api/prices/search?query={query}", query.trim())
          .retrieve()
          .body(ExternalInstrumentDto[].class));
      if (results == null) {
        return List.of();
      }
      List<InstrumentResponse> list = new ArrayList<>();
      for (ExternalInstrumentDto dto : results) {
        if (dto == null || dto.symbol() == null || dto.symbol().isBlank()) {
          continue;
        }
        Currency currency = parseInstrumentCurrency(dto.currency(), dto.symbol());
        if (currency == null) {
          continue;
        }
        InstrumentType type = parseInstrumentType(dto.type(), dto.symbol());
        list.add(new InstrumentResponse(null, dto.symbol(), dto.name(), type, currency));
      }
      return list;
    } catch (Exception e) {
      log.warn("External instrument search failed for query='{}': {}", query, e.getMessage());
      return List.of();
    }
  }

  private static Currency parseInstrumentCurrency(String rawCurrency, String symbol) {
    String normalized = Currency.normalizeCode(rawCurrency, null);
    if (normalized == null) {
      return null;
    }
    if (isSubunitGbp(rawCurrency, normalized)) {
      return Currency.GBP;
    }
    try {
      return Currency.valueOf(normalized);
    } catch (IllegalArgumentException e) {
      log.warn("Skipping external instrument {} due to unsupported currency {}", symbol, rawCurrency);
      return null;
    }
  }

  private InstrumentType parseInstrumentType(String rawType, String symbol) {
    if (rawType == null || rawType.isBlank()) {
      return InstrumentType.STOCK;
    }
    try {
      return InstrumentType.valueOf(rawType.toUpperCase());
    } catch (IllegalArgumentException e) {
      log.debug("Unknown instrument type '{}' for symbol {}, defaulting to STOCK", rawType, symbol);
      return InstrumentType.STOCK;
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
      log.warn("{} failed: {}", context, e.getMessage());
      throw new MarketDataUnavailableException(UNAVAILABLE_KEY, e);
    }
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

  // Smaller holdings are dropped and their value spread over the largest ones
  private static MonteCarloRequest capHoldings(MonteCarloRequest request) {
    List<MonteCarloEquityHolding> holdings = request.equityHoldings();
    if (holdings == null || holdings.size() <= MAX_PROJECTION_HOLDINGS) {
      return request;
    }
    List<MonteCarloEquityHolding> largest = holdings.stream()
        .sorted(Comparator.comparing(MonteCarloEquityHolding::valueBase).reversed())
        .limit(MAX_PROJECTION_HOLDINGS)
        .toList();
    BigDecimal valueScale = scaleToTotal(holdings, largest, MonteCarloEquityHolding::valueBase);
    BigDecimal weightScale = scaleToTotal(holdings, largest, MonteCarloEquityHolding::weight);
    List<MonteCarloEquityHolding> scaled = largest.stream()
        .map(h -> new MonteCarloEquityHolding(
            h.symbol(),
            h.categoryCode(),
            h.valueBase().multiply(valueScale).setScale(2, RoundingMode.HALF_UP),
            h.weight().multiply(weightScale).setScale(6, RoundingMode.HALF_UP)))
        .toList();
    return new MonteCarloRequest(
        request.horizonYears(), request.startDate(), scaled, request.bondSeed(),
        request.startInvestedCapital(), request.monthlyDca(), request.dcaEquityShare(),
        request.taxMode(), request.belkaTaxRate(), request.realMode(), request.bondRollover(),
        request.cpiPct(), request.targetGoal(), request.etfReturnOverridePct(), request.seed(),
        request.baseCurrency());
  }

  private static BigDecimal scaleToTotal(
      List<MonteCarloEquityHolding> all,
      List<MonteCarloEquityHolding> kept,
      Function<MonteCarloEquityHolding, BigDecimal> field) {
    BigDecimal total = all.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal keptTotal = kept.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    return keptTotal.signum() > 0
        ? total.divide(keptTotal, 10, RoundingMode.HALF_UP)
        : BigDecimal.ONE;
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
      throw new MarketDataUnavailableException("Market-data service unavailable for current CPI", e);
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
      throw new MarketDataUnavailableException("Market-data service unavailable for monthly CPI", e);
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

  private record ExternalInstrumentDto(String symbol, String name, String type, String currency) {}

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
      throw new MarketDataUnavailableException("Market-data service unavailable for NBP reference rates", e);
    }
  }

  @Override
  public pl.investassist.portfolio.dto.response.ProjectionResponse runMonteCarlo(MonteCarloRequest request) {
    MonteCarloRequest capped = capHoldings(request);
    try {
      var response = longTimeoutRestClient
          .post()
          .uri("/api/market/analytics/monte-carlo")
          .body(capped)
          .retrieve()
          .body(pl.investassist.portfolio.dto.response.ProjectionResponse.class);
      if (capped == request || response == null) {
        return response;
      }
      List<String> warnings = new ArrayList<>();
      if (response.proxyWarnings() != null) {
        warnings.addAll(response.proxyWarnings());
      }
      warnings.add("Projection simulates the " + MAX_PROJECTION_HOLDINGS + " largest of "
          + request.equityHoldings().size() + " holdings, scaled to the full equity value.");
      return new pl.investassist.portfolio.dto.response.ProjectionResponse(
          response.points(), warnings, response.summary());
    } catch (Exception e) {
      throw new MarketDataUnavailableException("Market-data service unavailable for Monte Carlo projection", e);
    }
  }

  private record RawInflationDto(BigDecimal currentCpi) {}

  private record RawMonthlyCpiDto(int year, int month, BigDecimal rate) {}

  private record RawNbpRefRateDto(String effectiveFrom, BigDecimal rate) {}
}
