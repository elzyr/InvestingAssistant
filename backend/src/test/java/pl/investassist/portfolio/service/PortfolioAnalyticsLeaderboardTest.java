package pl.investassist.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.marketdata.port.CurrencyDataPort;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.marketdata.port.PriceDataPort;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric.Status;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.repository.TransactionRepository;
import pl.investassist.portfolio.valuation.Timeframe;

class PortfolioAnalyticsLeaderboardTest {

  private static final Instant NOW_INSTANT = Instant.parse("2026-04-15T12:00:00Z");

  private TransactionRepository transactionRepository;
  private InstrumentRepository instrumentRepository;
  private PriceDataPort priceDataPort;
  private CurrencyDataPort currencyDataPort;
  private MarketAnalyticsPort marketAnalyticsPort;
  private PortfolioAnalyticsService analyticsService;

  @BeforeEach
  void setUp() {
    transactionRepository = mock(TransactionRepository.class);
    instrumentRepository = mock(InstrumentRepository.class);
    priceDataPort = mock(PriceDataPort.class);
    currencyDataPort = mock(CurrencyDataPort.class);
    marketAnalyticsPort = mock(MarketAnalyticsPort.class);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    when(marketAnalyticsPort.getInflation()).thenReturn(new InflationSnapshot(BigDecimal.ZERO, Map.of()));

    MarketSnapshotLoader loader =
        new MarketSnapshotLoader(priceDataPort, currencyDataPort, marketAnalyticsPort);
    analyticsService =
        new PortfolioAnalyticsService(
            transactionRepository,
            instrumentRepository,
            loader,
            Clock.fixed(NOW_INSTANT, ZoneOffset.UTC),
            txManager);
  }

  @Test
  void computeLeaderboardMetrics_emptyPortfolioReturnsEmptyForAllCurrenciesAndTimeframes() {
    Portfolio portfolio = portfolio(Currency.PLN);
    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN, Currency.EUR));

    assertThat(result).containsOnlyKeys(Currency.PLN, Currency.EUR);
    for (Currency currency : Set.of(Currency.PLN, Currency.EUR)) {
      assertThat(result.get(currency)).containsOnlyKeys(Timeframe.values());
      for (Timeframe timeframe : Timeframe.values()) {
        LeaderboardPortfolioMetric metric = result.get(currency).get(timeframe);
        assertThat(metric.status()).isEqualTo(Status.EMPTY);
        assertThat(metric.twrPct()).isNull();
        assertThat(metric.portfolioStartDate()).isNull();
        assertThat(metric.partialPeriod()).isFalse();
      }
    }
    verifyNoInteractions(priceDataPort, currencyDataPort);
  }

  @Test
  void computeLeaderboardMetrics_eurPortfolioViewedInPlnCompoundsPortfolioAndFxReturns() {
    Portfolio portfolio = portfolio(Currency.EUR);
    Instrument etf = instrument("SXR8.DE", Currency.EUR);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    Transaction buy =
        buyTx(portfolio, etf.getId(), "1", "100", Currency.EUR, startDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new MarketQuote(
                    "SXR8.DE", new BigDecimal("110"), new BigDecimal("108"), "EUR", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new PriceHistory(
                    "SXR8.DE",
                    "EUR",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            LocalDate.of(2026, 4, 15),
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any()))
        .thenReturn(
            Map.of(
                "EUR:PLN",
                new FxSeries(
                    "EUR",
                    "PLN",
                    new BigDecimal("4.40"),
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("4.00"),
                            LocalDate.of(2026, 4, 15),
                            new BigDecimal("4.40"))))));

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.EUR, Currency.PLN));

    LeaderboardPortfolioMetric eurYtd = result.get(Currency.EUR).get(Timeframe.YTD);
    assertThat(eurYtd.status()).isEqualTo(Status.RANKED);
    assertThat(eurYtd.twrPct()).isEqualByComparingTo("8.10");
    assertThat(eurYtd.portfolioStartDate()).isEqualTo(startDate);
    assertThat(eurYtd.partialPeriod()).isTrue();

    LeaderboardPortfolioMetric plnYtd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(plnYtd.status()).isEqualTo(Status.RANKED);
    assertThat(plnYtd.twrPct()).isEqualByComparingTo("18.91");
    assertThat(plnYtd.portfolioStartDate()).isEqualTo(startDate);
    assertThat(plnYtd.partialPeriod()).isTrue();

    LeaderboardPortfolioMetric plnThreeMonths =
        result.get(Currency.PLN).get(Timeframe.THREE_MONTHS);
    assertThat(plnThreeMonths.status()).isEqualTo(Status.RANKED);
    assertThat(plnThreeMonths.twrPct()).isEqualByComparingTo("18.91");
    assertThat(plnThreeMonths.partialPeriod()).isFalse();

    LeaderboardPortfolioMetric plnMax = result.get(Currency.PLN).get(Timeframe.MAX);
    assertThat(plnMax.status()).isEqualTo(Status.RANKED);
    assertThat(plnMax.twrPct()).isEqualByComparingTo("18.91");
    assertThat(plnMax.partialPeriod()).isFalse();
  }

  @Test
  void computeLeaderboardMetrics_neutralizesDepositBeforeFlatPeriod() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument etf = instrument("ETF.WA", Currency.PLN);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    LocalDate depositDate = LocalDate.of(2026, 2, 10);

    Transaction initialBuy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.PLN, startDate.atTime(10, 0));
    Transaction largeDeposit =
        buyTx(portfolio, etf.getId(), "100", "110", Currency.PLN, depositDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(initialBuy, largeDeposit));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new MarketQuote(
                    "ETF.WA", new BigDecimal("110"), new BigDecimal("110"), "PLN", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new PriceHistory(
                    "ETF.WA",
                    "PLN",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            depositDate.minusDays(1),
                            new BigDecimal("110"),
                            depositDate,
                            new BigDecimal("110"),
                            LocalDate.of(2026, 4, 15),
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    LeaderboardPortfolioMetric ytd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(ytd.status()).isEqualTo(Status.RANKED);
    assertThat(ytd.twrPct()).isEqualByComparingTo("8.10");
  }

  @Test
  void computeLeaderboardMetrics_marksTargetCurrencyDegradedWhenFxRateMissing() {
    Portfolio portfolio = portfolio(Currency.EUR);
    Instrument etf = instrument("SXR8.DE", Currency.EUR);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    Transaction buy =
        buyTx(portfolio, etf.getId(), "1", "100", Currency.EUR, startDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new MarketQuote(
                    "SXR8.DE", new BigDecimal("110"), new BigDecimal("108"), "EUR", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new PriceHistory(
                    "SXR8.DE",
                    "EUR",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            LocalDate.of(2026, 4, 15),
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.EUR, Currency.PLN));

    assertThat(result.get(Currency.EUR).get(Timeframe.YTD).status()).isEqualTo(Status.RANKED);
    assertThat(result.get(Currency.EUR).get(Timeframe.YTD).twrPct())
        .isEqualByComparingTo("8.10");

    LeaderboardPortfolioMetric degradedPln = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(degradedPln.status()).isEqualTo(Status.DEGRADED);
    assertThat(degradedPln.twrPct()).isNull();
  }

  @Test
  void computeLeaderboardMetrics_marksAllDegradedWhenPriceHistoryUnavailable() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument etf = instrument("ETF.WA", Currency.PLN);
    Transaction buy =
        buyTx(
            portfolio,
            etf.getId(),
            "10",
            "100",
            Currency.PLN,
            LocalDateTime.of(2026, 1, 10, 10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection())).thenReturn(Map.of());
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenThrow(new MarketDataUnavailableException("down"));

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    for (Timeframe timeframe : Timeframe.values()) {
      LeaderboardPortfolioMetric metric = result.get(Currency.PLN).get(timeframe);
      assertThat(metric.status()).isEqualTo(Status.DEGRADED);
      assertThat(metric.twrPct()).isNull();
    }
  }

  @Test
  void computeLeaderboardMetrics_multiYearPortfolioWith2026DepositProducesDistinctYtdAndMax() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument etf = instrument("ETF.WA", Currency.PLN);
    LocalDate start2025 = LocalDate.of(2025, 6, 1);
    LocalDate yearEnd2025 = LocalDate.of(2025, 12, 31);
    LocalDate deposit2026 = LocalDate.of(2026, 2, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction initialBuy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.PLN, start2025.atTime(10, 0));
    Transaction depositBuy =
        buyTx(portfolio, etf.getId(), "10", "125", Currency.PLN, deposit2026.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(initialBuy, depositBuy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new MarketQuote(
                    "ETF.WA", new BigDecimal("150"), new BigDecimal("150"), "PLN", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new PriceHistory(
                    "ETF.WA",
                    "PLN",
                    new TreeMap<>(
                        Map.of(
                            start2025,
                            new BigDecimal("100"),
                            yearEnd2025,
                            new BigDecimal("125"),
                            deposit2026.minusDays(1),
                            new BigDecimal("125"),
                            deposit2026,
                            new BigDecimal("125"),
                            today,
                            new BigDecimal("150"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    LeaderboardPortfolioMetric ytd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(ytd.status()).isEqualTo(Status.RANKED);
    assertThat(ytd.partialPeriod()).isFalse();
    assertThat(ytd.portfolioStartDate()).isEqualTo(start2025);
    assertThat(ytd.twrPct()).isEqualByComparingTo("16.51");

    LeaderboardPortfolioMetric max = result.get(Currency.PLN).get(Timeframe.MAX);
    assertThat(max.status()).isEqualTo(Status.RANKED);
    assertThat(max.partialPeriod()).isFalse();
    assertThat(max.twrPct()).isEqualByComparingTo("40.11");

    LeaderboardPortfolioMetric oneYear = result.get(Currency.PLN).get(Timeframe.ONE_YEAR);
    assertThat(oneYear.status()).isEqualTo(Status.RANKED);
    assertThat(oneYear.partialPeriod()).isTrue();
    assertThat(oneYear.twrPct()).isEqualByComparingTo("40.11");
  }

  @Test
  void computeLeaderboardMetrics_foreignPortfolioWithMidPeriodDepositAndChangingFxScalesFlows() {
    Portfolio portfolio = portfolio(Currency.EUR);
    Instrument etf = instrument("SXR8.DE", Currency.EUR);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    LocalDate depositDate = LocalDate.of(2026, 2, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction initialBuy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.EUR, startDate.atTime(10, 0));
    Transaction depositBuy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.EUR, depositDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(initialBuy, depositBuy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new MarketQuote(
                    "SXR8.DE", new BigDecimal("120"), new BigDecimal("120"), "EUR", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "SXR8.DE",
                new PriceHistory(
                    "SXR8.DE",
                    "EUR",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            depositDate.minusDays(1),
                            new BigDecimal("100"),
                            depositDate,
                            new BigDecimal("100"),
                            today,
                            new BigDecimal("120"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any()))
        .thenReturn(
            Map.of(
                "EUR:PLN",
                new FxSeries(
                    "EUR",
                    "PLN",
                    new BigDecimal("4.50"),
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("4.00"),
                            depositDate.minusDays(1),
                            new BigDecimal("4.20"),
                            depositDate,
                            new BigDecimal("4.20"),
                            today,
                            new BigDecimal("4.50"))))));

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.EUR, Currency.PLN));

    LeaderboardPortfolioMetric eurYtd = result.get(Currency.EUR).get(Timeframe.YTD);
    assertThat(eurYtd.status()).isEqualTo(Status.RANKED);
    assertThat(eurYtd.twrPct()).isEqualByComparingTo("16.20");

    LeaderboardPortfolioMetric plnYtd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(plnYtd.status()).isEqualTo(Status.RANKED);
    assertThat(plnYtd.twrPct()).isEqualByComparingTo("30.73");
  }

  @Test
  void computeLeaderboardMetrics_sellWithRealizedGainAppliesSettledTaxAcrossYears() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument etf = instrument("ETF.WA", Currency.PLN);
    LocalDate start2025 = LocalDate.of(2025, 6, 1);
    LocalDate sell2025 = LocalDate.of(2025, 11, 1);
    LocalDate yearEnd2025 = LocalDate.of(2025, 12, 31);
    LocalDate sell2026 = LocalDate.of(2026, 2, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction buy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.PLN, start2025.atTime(10, 0));
    Transaction firstSell =
        tx(
            portfolio,
            etf.getId(),
            TransactionType.SELL,
            "5",
            "120",
            Currency.PLN,
            sell2025.atTime(10, 0));
    Transaction secondSell =
        tx(
            portfolio,
            etf.getId(),
            TransactionType.SELL,
            "2",
            "150",
            Currency.PLN,
            sell2026.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy, firstSell, secondSell));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new MarketQuote(
                    "ETF.WA", new BigDecimal("180"), new BigDecimal("180"), "PLN", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new PriceHistory(
                    "ETF.WA",
                    "PLN",
                    new TreeMap<>(
                        Map.of(
                            start2025,
                            new BigDecimal("100"),
                            sell2025.minusDays(1),
                            new BigDecimal("120"),
                            sell2025,
                            new BigDecimal("120"),
                            yearEnd2025,
                            new BigDecimal("120"),
                            sell2026.minusDays(1),
                            new BigDecimal("150"),
                            sell2026,
                            new BigDecimal("150"),
                            today,
                            new BigDecimal("180"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    LeaderboardPortfolioMetric ytd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(ytd.status()).isEqualTo(Status.RANKED);
    assertThat(ytd.twrPct()).isEqualByComparingTo("41.82");

    LeaderboardPortfolioMetric max = result.get(Currency.PLN).get(Timeframe.MAX);
    assertThat(max.status()).isEqualTo(Status.RANKED);
    assertThat(max.twrPct()).isEqualByComparingTo("64.80");
  }

  @Test
  void computeLeaderboardMetrics_dividendAppliesSettledTaxToNetFlow() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument etf = instrument("ETF.WA", Currency.PLN);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    LocalDate dividendDate = LocalDate.of(2026, 2, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction buy =
        buyTx(portfolio, etf.getId(), "10", "100", Currency.PLN, startDate.atTime(10, 0));
    Transaction dividend =
        tx(
            portfolio,
            etf.getId(),
            TransactionType.DIVIDEND,
            "1",
            "100",
            Currency.PLN,
            dividendDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy, dividend));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(etf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new MarketQuote(
                    "ETF.WA", new BigDecimal("100"), new BigDecimal("100"), "PLN", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "ETF.WA",
                new PriceHistory(
                    "ETF.WA",
                    "PLN",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            dividendDate.minusDays(1),
                            new BigDecimal("100"),
                            dividendDate,
                            new BigDecimal("100"),
                            today,
                            new BigDecimal("100"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of());

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    LeaderboardPortfolioMetric ytd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(ytd.status()).isEqualTo(Status.RANKED);
    assertThat(ytd.twrPct()).isEqualByComparingTo("8.10");
  }

  @Test
  void computeLeaderboardMetrics_marksAllDegradedWhenCoreFxBatchThrowsMarketDataUnavailable() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument usdEtf = instrument("VOO", Currency.USD);
    LocalDate startDate = LocalDate.of(2026, 1, 10);

    Transaction buy =
        buyUsdInPlnPortfolio(portfolio, usdEtf.getId(), "1", "100", "4.00", startDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(usdEtf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "VOO",
                new MarketQuote("VOO", new BigDecimal("110"), new BigDecimal("110"), "USD", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "VOO",
                new PriceHistory(
                    "VOO",
                    "USD",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            LocalDate.of(2026, 4, 15),
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any()))
        .thenThrow(new MarketDataUnavailableException("fx service down"));

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN));

    for (Timeframe timeframe : Timeframe.values()) {
      LeaderboardPortfolioMetric metric = result.get(Currency.PLN).get(timeframe);
      assertThat(metric.status()).isEqualTo(Status.DEGRADED);
      assertThat(metric.twrPct()).isNull();
    }
  }

  @Test
  void computeLeaderboardMetrics_unavailableSingleExtraViewerFxDegradesOnlyThatCurrency() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument usdEtf = instrument("VOO", Currency.USD);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction buy =
        buyUsdInPlnPortfolio(portfolio, usdEtf.getId(), "1", "100", "4.00", startDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(usdEtf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "VOO",
                new MarketQuote("VOO", new BigDecimal("110"), new BigDecimal("110"), "USD", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "VOO",
                new PriceHistory(
                    "VOO",
                    "USD",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            today,
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Collection<CurrencyPair> pairs = inv.getArgument(0);
              if (pairs.contains(new CurrencyPair("PLN", "CHF"))) {
                throw new MarketDataUnavailableException("PLN:CHF unavailable");
              }
              return Map.of(
                  "USD:PLN",
                  new FxSeries(
                      "USD",
                      "PLN",
                      new BigDecimal("4.00"),
                      new TreeMap<>(
                          Map.of(
                              startDate,
                              new BigDecimal("4.00"),
                              today,
                              new BigDecimal("4.00")))));
            });

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN, Currency.CHF));

    LeaderboardPortfolioMetric plnYtd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(plnYtd.status()).isEqualTo(Status.RANKED);
    assertThat(plnYtd.twrPct()).isEqualByComparingTo("8.10");

    LeaderboardPortfolioMetric chfYtd = result.get(Currency.CHF).get(Timeframe.YTD);
    assertThat(chfYtd.status()).isEqualTo(Status.DEGRADED);
    assertThat(chfYtd.twrPct()).isNull();
  }

  @Test
  void computeLeaderboardMetrics_extraFxBatchFailureFallsBackPerPairAndIsolatesMissingCurrency() {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument usdEtf = instrument("VOO", Currency.USD);
    LocalDate startDate = LocalDate.of(2026, 1, 10);
    LocalDate today = LocalDate.of(2026, 4, 15);

    Transaction buy =
        buyUsdInPlnPortfolio(portfolio, usdEtf.getId(), "1", "100", "4.00", startDate.atTime(10, 0));

    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
        .thenReturn(List.of(buy));
    when(instrumentRepository.findAllById(anyCollection())).thenReturn(List.of(usdEtf));
    when(priceDataPort.getBatchQuotes(anyCollection()))
        .thenReturn(
            Map.of(
                "VOO",
                new MarketQuote("VOO", new BigDecimal("110"), new BigDecimal("110"), "USD", false)));
    when(priceDataPort.getBatchHistory(anyCollection(), any()))
        .thenReturn(
            Map.of(
                "VOO",
                new PriceHistory(
                    "VOO",
                    "USD",
                    new TreeMap<>(
                        Map.of(
                            startDate,
                            new BigDecimal("100"),
                            today,
                            new BigDecimal("110"))))));
    when(currencyDataPort.getBatchFxHistory(anyCollection(), any(), any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Collection<CurrencyPair> pairs = inv.getArgument(0);
              if (pairs.equals(Set.of(new CurrencyPair("USD", "PLN")))) {
                return Map.of(
                    "USD:PLN",
                    new FxSeries(
                        "USD",
                        "PLN",
                        new BigDecimal("4.00"),
                        new TreeMap<>(
                            Map.of(
                                startDate,
                                new BigDecimal("4.00"),
                                today,
                                new BigDecimal("4.00")))));
              }
              if (pairs.size() > 1 || pairs.contains(new CurrencyPair("PLN", "CHF"))) {
                throw new MarketDataUnavailableException("PLN:CHF unavailable");
              }
              if (pairs.equals(Set.of(new CurrencyPair("PLN", "EUR")))) {
                return Map.of(
                    "PLN:EUR",
                    new FxSeries(
                        "PLN",
                        "EUR",
                        new BigDecimal("0.30"),
                        new TreeMap<>(
                            Map.of(
                                startDate,
                                new BigDecimal("0.25"),
                                today,
                                new BigDecimal("0.30")))));
              }
              return Map.of();
            });

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> result =
        analyticsService.computeLeaderboardMetrics(
            portfolio, Set.of(Currency.PLN, Currency.EUR, Currency.CHF));

    LeaderboardPortfolioMetric plnYtd = result.get(Currency.PLN).get(Timeframe.YTD);
    assertThat(plnYtd.status()).isEqualTo(Status.RANKED);
    assertThat(plnYtd.twrPct()).isEqualByComparingTo("8.10");

    LeaderboardPortfolioMetric eurYtd = result.get(Currency.EUR).get(Timeframe.YTD);
    assertThat(eurYtd.status()).isEqualTo(Status.RANKED);
    assertThat(eurYtd.twrPct()).isEqualByComparingTo("29.72");

    LeaderboardPortfolioMetric chfYtd = result.get(Currency.CHF).get(Timeframe.YTD);
    assertThat(chfYtd.status()).isEqualTo(Status.DEGRADED);
    assertThat(chfYtd.twrPct()).isNull();
  }

  private static Portfolio portfolio(Currency baseCurrency) {
    Portfolio portfolio = new Portfolio();
    portfolio.setId(UUID.randomUUID());
    portfolio.setUserId(UUID.randomUUID());
    portfolio.setName("Test");
    portfolio.setBaseCurrency(baseCurrency);
    return portfolio;
  }

  private static Instrument instrument(String symbol, Currency currency) {
    Instrument instrument = new Instrument();
    instrument.setId(UUID.randomUUID());
    instrument.setSymbol(symbol);
    instrument.setName(symbol);
    instrument.setType(InstrumentType.ETF);
    instrument.setCurrency(currency);
    return instrument;
  }

  private static Transaction buyTx(
      Portfolio portfolio,
      UUID instrumentId,
      String quantity,
      String price,
      Currency currency,
      LocalDateTime executedAt) {
    BigDecimal qty = new BigDecimal(quantity);
    BigDecimal unitPrice = new BigDecimal(price);
    Transaction tx = new Transaction();
    tx.setId(UUID.randomUUID());
    tx.setPortfolio(portfolio);
    tx.setInstrumentId(instrumentId);
    tx.setTransactionType(TransactionType.BUY);
    tx.setQuantity(qty);
    tx.setPrice(unitPrice);
    tx.setCommission(BigDecimal.ZERO);
    tx.setCurrency(currency);
    tx.setExchangeRate(BigDecimal.ONE);
    tx.setExchangeRateToBase(BigDecimal.ONE);
    tx.setBaseAmount(qty.multiply(unitPrice));
    tx.setExecutedAt(executedAt);
    return tx;
  }

  private static Transaction tx(
      Portfolio portfolio,
      UUID instrumentId,
      TransactionType type,
      String quantity,
      String price,
      Currency currency,
      LocalDateTime executedAt) {
    BigDecimal qty = new BigDecimal(quantity);
    BigDecimal unitPrice = new BigDecimal(price);
    Transaction tx = new Transaction();
    tx.setId(UUID.randomUUID());
    tx.setPortfolio(portfolio);
    tx.setInstrumentId(instrumentId);
    tx.setTransactionType(type);
    tx.setQuantity(qty);
    tx.setPrice(unitPrice);
    tx.setCommission(BigDecimal.ZERO);
    tx.setCurrency(currency);
    tx.setExchangeRate(BigDecimal.ONE);
    tx.setExchangeRateToBase(BigDecimal.ONE);
    tx.setBaseAmount(qty.multiply(unitPrice));
    tx.setExecutedAt(executedAt);
    return tx;
  }

  private static Transaction buyUsdInPlnPortfolio(
      Portfolio portfolio,
      UUID instrumentId,
      String quantity,
      String priceUsd,
      String usdToPln,
      LocalDateTime executedAt) {
    BigDecimal qty = new BigDecimal(quantity);
    BigDecimal unitPrice = new BigDecimal(priceUsd);
    BigDecimal rate = new BigDecimal(usdToPln);
    Transaction tx = new Transaction();
    tx.setId(UUID.randomUUID());
    tx.setPortfolio(portfolio);
    tx.setInstrumentId(instrumentId);
    tx.setTransactionType(TransactionType.BUY);
    tx.setQuantity(qty);
    tx.setPrice(unitPrice);
    tx.setCommission(BigDecimal.ZERO);
    tx.setCurrency(Currency.USD);
    tx.setExchangeRate(BigDecimal.ONE);
    tx.setExchangeRateToBase(rate);
    tx.setBaseAmount(qty.multiply(unitPrice).multiply(rate));
    tx.setExecutedAt(executedAt);
    return tx;
  }
}
