package pl.investassist.marketdata.client;

import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;

@Component
public class MarketDataHttpClient {

  private static final Logger log = LoggerFactory.getLogger(MarketDataHttpClient.class);

  static final String UNAVAILABLE_KEY = "error.market_data_unavailable";
  private static final String BAD_REQUEST_KEY = "error.bad_request";
  private static final long RETRY_DELAY_MILLIS = 250;
  private static final Set<Integer> RETRYABLE_STATUSES = Set.of(502, 503, 504);

  private final RestClient standardClient;
  private final RestClient longTimeoutClient;

  @Autowired
  public MarketDataHttpClient(@Value("${services.market-data-service.url}") String baseUrl) {
    // Uvicorn drops request bodies on the HTTP/2 upgrade attempt
    HttpClient httpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .build();
    this.standardClient = buildClient(httpClient, baseUrl, Duration.ofSeconds(15));
    this.longTimeoutClient = buildClient(httpClient, baseUrl, Duration.ofSeconds(40));
  }

  MarketDataHttpClient(RestClient restClient) {
    this.standardClient = restClient;
    this.longTimeoutClient = restClient;
  }

  private static RestClient buildClient(HttpClient httpClient, String baseUrl, Duration readTimeout) {
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(readTimeout);
    return RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(factory)
        .build();
  }

  RestClient standard() {
    return standardClient;
  }

  <T> T executeStandard(Supplier<T> request, String context) {
    return execute(request, context, true);
  }

  <T> T getLong(String uri, Class<T> responseType, String context) {
    return execute(() -> longTimeoutClient.get().uri(uri).retrieve().body(responseType), context, false);
  }

  <T> T getLong(String uri, ParameterizedTypeReference<T> responseType, String context) {
    return execute(() -> longTimeoutClient.get().uri(uri).retrieve().body(responseType), context, false);
  }

  <T> T postLong(String uri, Object body, Class<T> responseType, String context) {
    return execute(
        () -> longTimeoutClient.post()
            .uri(uri)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .body(responseType),
        context,
        true);
  }

  <I, T> Map<String, T> postChunked(
      String uri,
      List<I> items,
      int chunkSize,
      Function<List<I>, Object> bodyForChunk,
      ParameterizedTypeReference<Map<String, T>> typeRef,
      String context) {
    Map<String, T> merged = new LinkedHashMap<>();
    for (int from = 0; from < items.size(); from += chunkSize) {
      List<I> chunk = items.subList(from, Math.min(from + chunkSize, items.size()));
      merged.putAll(postBatch(uri, bodyForChunk.apply(chunk), typeRef, context));
    }
    return merged;
  }

  private <T> Map<String, T> postBatch(
      String uri,
      Object body,
      ParameterizedTypeReference<Map<String, T>> typeRef,
      String context) {
    return execute(
        () -> {
          Map<String, T> response = longTimeoutClient.post()
              .uri(uri)
              .contentType(MediaType.APPLICATION_JSON)
              .body(body)
              .retrieve()
              .body(typeRef);
          return response != null ? response : Map.of();
        },
        context,
        true);
  }

  private <T> T execute(Supplier<T> request, String context, boolean mapClientRejections) {
    try {
      T response = withRetry(request);
      if (response == null) {
        throw new MarketDataUnavailableException(UNAVAILABLE_KEY);
      }
      return response;
    } catch (MarketDataUnavailableException e) {
      throw e;
    } catch (HttpClientErrorException e) {
      int status = e.getStatusCode().value();
      if (mapClientRejections && (status == 400 || status == 422)) {
        log.warn("{} rejected: {}", context, e.getMessage());
        throw new IllegalArgumentException(BAD_REQUEST_KEY, e);
      }
      throw unavailable(context, e);
    } catch (Exception e) {
      throw unavailable(context, e);
    }
  }

  static <T> T withRetry(Supplier<T> request) {
    try {
      return request.get();
    } catch (ResourceAccessException e) {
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

  private static MarketDataUnavailableException unavailable(String context, Exception cause) {
    log.warn("{} failed: {}", context, cause.getMessage());
    return new MarketDataUnavailableException(UNAVAILABLE_KEY, cause);
  }

  static LocalDate parseLocalDateOrNull(String raw) {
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
}
