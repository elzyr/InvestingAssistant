package pl.investassist.marketdata.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withRawStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.ProjectionResponse;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.ExternalInstrument;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.MonteCarloBondSeed;
import pl.investassist.marketdata.model.MonteCarloRequest;
import pl.investassist.marketdata.model.PriceHistory;
import tools.jackson.databind.ObjectMapper;

class MarketDataClientTest {

  private MockRestServiceServer server;
  private PriceDataClient priceClient;
  private CurrencyDataClient currencyClient;
  private MarketAnalyticsClient analyticsClient;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost");
    server = MockRestServiceServer.bindTo(builder).build();
    MarketDataHttpClient http = new MarketDataHttpClient(builder.build());
    priceClient = new PriceDataClient(http);
    currencyClient = new CurrencyDataClient(http);
    analyticsClient = new MarketAnalyticsClient(http);
  }

  @Test
  void getExchangeRate_validatesNullsReturnsSameCurrencyOneAndParsesRemoteRate() {
    assertThatThrownBy(() -> currencyClient.getExchangeRate(null, Currency.PLN, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> currencyClient.getExchangeRate(Currency.USD, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(currencyClient.getExchangeRate(Currency.PLN, Currency.PLN, null))
        .isEqualByComparingTo("1");

    server.expect(requestTo("http://localhost/api/currencies/rate?from_currency=USD&to_currency=PLN&date=2025-05-10"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("{\"rate\":4.025}", MediaType.APPLICATION_JSON));

    BigDecimal rate = currencyClient.getExchangeRate(Currency.USD, Currency.PLN, LocalDate.of(2025, 5, 10));
    assertThat(rate).isEqualByComparingTo("4.025");
    server.verify();
  }

  @Test
  void searchInstruments_returnsRawListingsAndSkipsNullOrBlankSymbols() {
    server.expect(requestTo("http://localhost/api/prices/search?query=mixed"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(
            """
            [
              null,
              {"symbol":"   ","name":"Blank Symbol","type":"STOCK","currency":"PLN"},
              {"symbol":"B.L","name":"Yahoo Pence","type":"STOCK","currency":"GBp"}
            ]
            """,
            MediaType.APPLICATION_JSON));

    assertThat(priceClient.searchInstruments("mixed")).containsExactly(
        new ExternalInstrument("B.L", "Yahoo Pence", "STOCK", "GBp"));
    server.verify();
  }

  @Test
  void searchInstruments_encodesQueryExactlyOnce() {
    server.expect(requestTo("http://localhost/api/prices/search?query=S%26P%20500%2B"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

    priceClient.searchInstruments(" S&P 500+ ");

    server.verify();
  }

  @Test
  void getBatchQuotes_splitsRequestsAtServiceLimit() {
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andRespond(withSuccess(
            "{\"S0\":{\"symbol\":\"S0\",\"price\":1,\"currency\":\"PLN\"}}",
            MediaType.APPLICATION_JSON));
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andRespond(withSuccess(
            "{\"S100\":{\"symbol\":\"S100\",\"price\":2,\"currency\":\"PLN\"}}",
            MediaType.APPLICATION_JSON));

    List<String> symbols = java.util.stream.IntStream.range(0, 101).mapToObj(i -> "S" + i).toList();

    assertThat(priceClient.getBatchQuotes(symbols)).containsOnlyKeys("S0", "S100");
    server.verify();
  }

  @Test
  void getBatchQuotes_marksDatabaseFallbackAsStaleWithoutDailyChange() {
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andRespond(withSuccess(
            "{\"OLD\":{\"symbol\":\"OLD\",\"price\":5,\"previousClose\":5,\"currency\":\"PLN\","
                + "\"source\":\"db_fallback\"}}",
            MediaType.APPLICATION_JSON));

    MarketQuote quote = priceClient.getBatchQuotes(List.of("OLD")).get("OLD");

    assertThat(quote.stale()).isTrue();
    assertThat(quote.unavailable()).isFalse();
    assertThat(quote.price()).isEqualByComparingTo("5");
    assertThat(quote.previousClose()).isNull();
    server.verify();
  }

  @Test
  void failuresCarryOnlyTheTranslatableKey() {
    server.expect(requestTo("http://localhost/api/market/inflation"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> analyticsClient.getInflation())
        .hasMessage("error.market_data_unavailable");
  }

  @Test
  void getInflation_parsesCurrentCpiAndMonthlyRatesInSingleRequest() {
    server.expect(requestTo("http://localhost/api/market/inflation"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(
            """
            {
              "currentCpi": 4.9,
              "monthly": [
                {"year": 2025, "month": 1, "rate": 4.7},
                {"year": 2025, "month": 2, "rate": null},
                null
              ]
            }
            """,
            MediaType.APPLICATION_JSON));

    var snapshot = analyticsClient.getInflation();

    assertThat(snapshot.currentCpi()).isEqualByComparingTo("4.9");
    assertThat(snapshot.monthlyByYear()).containsOnlyKeys(2025);
    assertThat(snapshot.monthlyByYear().get(2025)).containsEntry(1, new BigDecimal("4.7"));
    assertThat(snapshot.monthlyByYear().get(2025)).doesNotContainKey(2);
    server.verify();
  }

  @Test
  void getBatchQuotes_retriesOnceOnGatewayError() {
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    assertThat(priceClient.getBatchQuotes(List.of("AAPL"))).isEmpty();
    server.verify();
  }

  @Test
  void getQuote_encodesSymbolAndKeepsUnavailabilityFlag() {
    server.expect(requestTo("http://localhost/api/prices/%5EGSPC"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(
            "{\"symbol\":\"^GSPC\",\"price\":5,\"previousClose\":4,\"change\":1,\"changePercent\":25,"
                + "\"currency\":\"USD\",\"source\":\"cache\",\"isUnavailable\":false}",
            MediaType.APPLICATION_JSON));

    var quote = priceClient.getQuote("^GSPC");

    assertThat(quote.price()).isEqualByComparingTo("5");
    assertThat(quote.changePercent()).isEqualByComparingTo("25");
    assertThat(quote.isUnavailable()).isFalse();
    assertThat(new ObjectMapper().writeValueAsString(quote))
        .contains("\"isUnavailable\":false");
    server.verify();
  }

  @Test
  void getPortfolioStats_separatesRejectedRequestsFromOutages() {
    for (int status : new int[] {400, 422, 500}) {
      server.expect(requestTo("http://localhost/api/market/analytics/portfolio-stats"))
          .andRespond(withRawStatus(status));
    }
    var request = new PortfolioStatsRequestDto(List.of(), "PLN");

    for (int i = 0; i < 2; i++) {
      assertThatThrownBy(() -> analyticsClient.getPortfolioStats(request))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("error.bad_request");
    }
    assertThatThrownBy(() -> analyticsClient.getPortfolioStats(request))
        .isInstanceOf(MarketDataUnavailableException.class);
    server.verify();
  }

  @Test
  void getQuote_mapsUnknownSymbolToNotFound() {
    server.expect(requestTo("http://localhost/api/prices/NOPE"))
        .andRespond(withResourceNotFound());

    assertThatThrownBy(() -> priceClient.getQuote("NOPE"))
        .isInstanceOf(ResourceNotFoundException.class);
    server.verify();
  }

  @Test
  void getPortfolioStats_postsBaseCurrencyAndParsesMatrices() {
    server.expect(requestTo("http://localhost/api/market/analytics/portfolio-stats"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.baseCurrency").value("EUR"))
        .andExpect(jsonPath("$.holdings[0].symbol").value("VWCE.DE"))
        .andRespond(withSuccess(
            """
            {"weightedReturn":0.07,"weightedVolatility":null,"weightedTer":0.0022,
             "instruments":[{"symbol":"VWCE.DE","weight":1.0,"value":10.0,"annualReturn":0.07,
                             "annualVolatility":null,"ter":0.0022,"currency":"EUR"}],
             "symbols":["VWCE.DE"],
             "correlationMatrix":{"VWCE.DE":{"VWCE.DE":1.0}},
             "covarianceMatrix":{}}
            """,
            MediaType.APPLICATION_JSON));

    var stats = analyticsClient.getPortfolioStats(new PortfolioStatsRequestDto(
        List.of(new PortfolioStatsRequestDto.Holding(
            "VWCE.DE", BigDecimal.ZERO, BigDecimal.TEN)),
        "EUR"));

    assertThat(stats.weightedReturn()).isEqualByComparingTo("0.07");
    assertThat(stats.weightedVolatility()).isNull();
    assertThat(stats.instruments()).singleElement()
        .satisfies(i -> assertThat(i.ter()).isEqualByComparingTo("0.0022"));
    assertThat(stats.correlationMatrix().get("VWCE.DE").get("VWCE.DE")).isEqualByComparingTo("1");
    server.verify();
  }

  @Test
  void getBatchQuotes_marksMissingCurrencyAsUnavailableAndPreservesNullPreviousClose() {
    server.expect(requestTo("http://localhost/api/prices/batch"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(
            """
            {
              "CNDX.L":{"symbol":"CNDX.L","price":820.5,"previousClose":null,"currency":"GBP","isUnavailable":false},
              "MISSING":{"symbol":"MISSING","price":10.0,"previousClose":null,"currency":null,"isUnavailable":false}
            }
            """,
            MediaType.APPLICATION_JSON));

    Map<String, MarketQuote> quotes =
        priceClient.getBatchQuotes(List.of(" cndx.l ", "CNDX.L", "MISSING", ""));
    assertThat(quotes).containsKeys("CNDX.L", "MISSING");
    assertThat(quotes.get("CNDX.L").currency()).isEqualTo("GBP");
    assertThat(quotes.get("CNDX.L").previousClose()).isNull();
    assertThat(quotes.get("CNDX.L").unavailable()).isFalse();
    assertThat(quotes.get("MISSING").unavailable()).isTrue();
    server.verify();
  }

  @Test
  void getBatchHistory_acceptsNormalizedGbpAndSkipsMalformedDates() {
    server.expect(requestTo("http://localhost/api/prices/history/batch"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.symbols[0]").value("CNDX.L"))
        .andExpect(jsonPath("$.interval").value("1d"))
        .andExpect(jsonPath("$.start_date").value("2025-05-01"))
        .andExpect(jsonPath("$.period").doesNotExist())
        .andRespond(withSuccess(
            """
            {
              "CNDX.L":{
                "symbol":"CNDX.L",
                "currency":"GBP",
                "history":[
                  {"date":"2025-05-09","close":810.0},
                  {"date":"bad-date","close":999.0}
                ]
              }
            }
            """,
            MediaType.APPLICATION_JSON));

    Map<String, PriceHistory> history =
        priceClient.getBatchHistory(List.of("CNDX.L"), LocalDate.of(2025, 5, 1));
    assertThat(history).containsKey("CNDX.L");
    assertThat(history.get("CNDX.L").currency()).isEqualTo("GBP");
    assertThat(history.get("CNDX.L").closesByDate())
        .containsExactly(Map.entry(LocalDate.of(2025, 5, 9), new BigDecimal("810.0")));
    server.verify();
  }

  @Test
  void runMonteCarlo_parsesMarketDataServicePayloadWithoutDegradedFlag() {
    server.expect(requestTo("http://localhost/api/market/analytics/monte-carlo"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(
            """
            {
              "points":[
                {"monthOffset":0,"date":"2026-04-15","p10":1000.0,"p50":1000.0,"p90":1000.0,"invested":1000.0},
                {"monthOffset":1,"date":"2026-05-15","p10":980.12,"p50":1010.5,"p90":1042.9,"invested":1000.0}
              ],
              "proxyWarnings":["proxy used for ABC"],
              "summary":{
                "terminalP10":980.12,"terminalP50":1010.5,"terminalP90":1042.9,
                "totalInvested":1000.0,"goalProbability":null
              }
            }
            """,
            MediaType.APPLICATION_JSON));

    ProjectionResponse projection = analyticsClient.runMonteCarlo(sampleMonteCarloRequest());

    assertThat(projection.degraded()).isFalse();
    assertThat(projection.points()).hasSize(2);
    assertThat(projection.points().getLast().date()).isEqualTo(LocalDate.of(2026, 5, 15));
    assertThat(projection.points().getLast().p50()).isEqualByComparingTo("1010.5");
    assertThat(projection.proxyWarnings()).containsExactly("proxy used for ABC");
    assertThat(projection.summary().terminalP90()).isEqualByComparingTo("1042.9");
    assertThat(projection.summary().goalProbability()).isNull();
    server.verify();
  }

  @Test
  void runMonteCarlo_wrapsServiceErrorsAsMarketDataUnavailable() {
    server.expect(requestTo("http://localhost/api/market/analytics/monte-carlo"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> analyticsClient.runMonteCarlo(sampleMonteCarloRequest()))
        .isInstanceOf(MarketDataUnavailableException.class);
    server.verify();
  }

  private static MonteCarloRequest sampleMonteCarloRequest() {
    return new MonteCarloRequest(
        1,
        "2026-04-15",
        List.of(),
        new MonteCarloBondSeed(
            new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("5.00"), null, 12, 36),
        new BigDecimal("1000"),
        BigDecimal.ZERO,
        0.5,
        "NETTO",
        new BigDecimal("0.19"),
        false,
        true,
        null,
        null,
        null,
        42,
        "PLN");
  }

  @Test
  void getNbpTaxRate_callsStrictPriorDayEndpoint() {
    server.expect(requestTo("http://localhost/api/currencies/nbp-tax-rate?from_currency=USD&to_currency=PLN&date=2025-05-09"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("{\"rate\":4.25,\"effectiveDate\":\"2025-05-08\"}", MediaType.APPLICATION_JSON));

    BigDecimal rate = currencyClient.getNbpTaxRate(Currency.USD, Currency.PLN, LocalDate.of(2025, 5, 9));
    assertThat(rate).isEqualByComparingTo("4.25");
    server.verify();
  }

  @Test
  void getBatchFxHistory_handlesIdentityPairsSerializesSnakeCaseAndParsesRates() {
    server.expect(requestTo("http://localhost/api/currencies/history/batch"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.pairs[0].from_currency").value("USD"))
        .andExpect(jsonPath("$.pairs[0].to_currency").value("PLN"))
        .andExpect(jsonPath("$.start_date").value("2025-05-01"))
        .andExpect(jsonPath("$.end_date").doesNotExist())
        .andRespond(withSuccess(
            "{\"USD:PLN\":{\"from\":\"USD\",\"to\":\"PLN\",\"spotRate\":4.05,\"rates\":{\"2025-05-02\":4.01}}}",
            MediaType.APPLICATION_JSON));

    var fx = currencyClient.getBatchFxHistory(
        List.of(new CurrencyPair("PLN", "PLN"), new CurrencyPair("usd", "pln")),
        LocalDate.of(2025, 5, 1),
        null);

    assertThat(fx).containsOnlyKeys("PLN:PLN", "USD:PLN");
    assertThat(fx.get("PLN:PLN").spotRate()).isEqualByComparingTo("1");
    assertThat(fx.get("USD:PLN").resolveRate(LocalDate.of(2025, 5, 2), false)).isEqualByComparingTo("4.01");
    server.verify();
  }
}
