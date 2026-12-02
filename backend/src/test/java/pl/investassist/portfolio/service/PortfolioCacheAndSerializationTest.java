package pl.investassist.portfolio.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.config.CacheConfig;
import pl.investassist.instrument.dto.InstrumentResponse;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.portfolio.dto.response.AnnualReportResponse;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.marketdata.dto.ProjectionResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.marketdata.model.ExternalInstrument;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.MonteCarloRequest;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.marketdata.port.CurrencyDataPort;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.marketdata.port.PriceDataPort;
import pl.investassist.portfolio.repository.TransactionRepository;
import pl.investassist.portfolio.valuation.AnnualReportEngine;
import pl.investassist.portfolio.valuation.TaxMode;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.portfolio.valuation.TimelineEngine;
import pl.investassist.portfolio.valuation.ValuationEngine;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PortfolioCacheAndSerializationTest {

    private interface TestMarketDataPorts extends PriceDataPort, CurrencyDataPort, MarketAnalyticsPort {}

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 4, 15, 12, 0);

    @Test
    void springCacheable_closesReadOnlyTxBeforeHttpAndRecomputesAcrossAnyYearAfterEvict() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Transaction buy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("1"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2026, 1, 10, 10, 0), null, null, null);

        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of(buy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenReturn(Map.of(
                "SXR8.DE", new MarketQuote("SXR8.DE", new BigDecimal("450"), new BigDecimal("445"), "EUR", false)));
        when(marketDataPort.getBatchHistory(anyCollection(), any())).thenReturn(Map.of(
                "SXR8.DE", new PriceHistory("SXR8.DE", "EUR", new TreeMap<>(Map.of(
                        LocalDate.of(2026, 1, 1), new BigDecimal("400"))))));
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "EUR:PLN", new FxSeries("EUR", "PLN", new BigDecimal("4.25"), new TreeMap<>(Map.of(
                        LocalDate.of(2026, 1, 1), new BigDecimal("4.25"),
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.25"))))));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(new BigDecimal("3.0"), Map.of()));

        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(TransactionRepository.class, () -> txRepo);
            ctx.registerBean(InstrumentRepository.class, () -> instRepo);
            ctx.registerBean(PriceDataPort.class, () -> marketDataPort);
            ctx.registerBean(CurrencyDataPort.class, () -> marketDataPort);
            ctx.registerBean(MarketAnalyticsPort.class, () -> marketDataPort);
            ctx.registerBean(PlatformTransactionManager.class, () -> txManager);
            ctx.register(TestCacheWiringConfig.class);
            ctx.refresh();

            PortfolioAnalyticsService analytics = ctx.getBean(PortfolioAnalyticsService.class);
            PortfolioCacheService cacheService = ctx.getBean(PortfolioCacheService.class);

            analytics.getValuation(portfolio, TaxMode.NETTO);
            analytics.getValuation(portfolio, TaxMode.NETTO);
            verify(txRepo, times(1)).findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId());

            ArgumentCaptor<TransactionDefinition> txDefCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
            verify(txManager).getTransaction(txDefCaptor.capture());
            assertThat(txDefCaptor.getValue().isReadOnly()).isTrue();

            InOrder inOrder = inOrder(txRepo, txManager, marketDataPort);
            inOrder.verify(txRepo).findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId());
            inOrder.verify(txManager).commit(any());
            inOrder.verify(marketDataPort).getBatchQuotes(anyCollection());

            analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            verify(txRepo, times(2)).findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId());

            analytics.getAnnualReport(portfolio, 2005, TaxMode.NETTO);
            analytics.getAnnualReport(portfolio, 2005, TaxMode.NETTO);
            verify(txRepo, times(3)).findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId());

            cacheService.evictPortfolio(portfolio.getId());
            assertThat(cacheService.versionOf(portfolio.getId())).isEqualTo("1");

            analytics.getValuation(portfolio, TaxMode.NETTO);
            analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            analytics.getAnnualReport(portfolio, 2005, TaxMode.NETTO);
            verify(txRepo, times(6)).findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void portfolioCacheServiceWithRedisTemplateRefreshesTtlOnEvictAndBypassesCacheOnRedisError() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        UUID portfolioId = UUID.randomUUID();
        String expectedKey = CacheConfig.KEY_PREFIX + "portfolioVersion::" + portfolioId;
        when(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), any(), any()))
                .thenReturn(1L, 3L)
                .thenThrow(new RuntimeException("Redis timeout"));
        when(valueOps.get(expectedKey)).thenReturn("3");

        PortfolioCacheService service = new PortfolioCacheService(redisTemplate);
        service.evictPortfolio(portfolioId);
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), eq("1"), eq("86400"));
        assertThat(service.isCacheEnabled(portfolioId)).isTrue();

        service.evictPortfolio(portfolioId);
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), eq("2"), eq("86400"));
        assertThat(service.versionOf(portfolioId)).isEqualTo("3");

        service.evictPortfolio(portfolioId);
        assertThat(service.isCacheEnabled(portfolioId)).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void portfolioCacheServiceVersionOfTakesMaxOfLocalAndExpiredRedisRemote() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        UUID portfolioId = UUID.randomUUID();
        String expectedKey = CacheConfig.KEY_PREFIX + "portfolioVersion::" + portfolioId;
        when(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), any(), any()))
                .thenReturn(5L);
        when(valueOps.get(expectedKey)).thenReturn("1");

        PortfolioCacheService service = new PortfolioCacheService(redisTemplate);
        service.evictPortfolio(portfolioId);
        assertThat(service.versionOf(portfolioId)).isEqualTo("5");
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictPortfolio_whenRedisFailsAndLaterResetsBelowLocal_maintainsMonotonicVersions() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        UUID portfolioId = UUID.randomUUID();
        String expectedKey = CacheConfig.KEY_PREFIX + "portfolioVersion::" + portfolioId;
        when(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), any(), any()))
                .thenThrow(new RuntimeException("Redis connection lost"))
                .thenReturn(2L);

        PortfolioCacheService service = new PortfolioCacheService(redisTemplate);
        service.evictPortfolio(portfolioId);
        assertThat(service.versionOf(portfolioId)).isEqualTo("1");

        service.evictPortfolio(portfolioId);
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class), eq(List.of(expectedKey)), eq("2"), eq("86400"));
        when(valueOps.get(expectedKey)).thenReturn("2");
        assertThat(service.versionOf(portfolioId)).isEqualTo("2");
    }

    @Test
    void analyticsServiceFutureYearReportSkipsMarketDataCallsWithInvalidDateRange() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Transaction buy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("1"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2026, 2, 10, 10, 0), null, null, null);
        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of(buy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf));

        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC);
        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                txRepo, instRepo, marketDataPort, marketDataPort, marketDataPort, fixedClock, txManager);

        AnnualReportResponse futureReport = service.getAnnualReport(portfolio, 2027, TaxMode.NETTO);
        assertThat(futureReport.year()).isEqualTo(2027);
        assertThat(futureReport.months()).allMatch(m -> m.status() == AnnualReportResponse.MonthStatus.FUTURE);
        verify(marketDataPort, times(0)).getBatchFxHistory(any(), any(), any());
        verify(marketDataPort, times(0)).getBatchHistory(any(), any());
        verify(marketDataPort, times(0)).getBatchQuotes(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void analyticsServiceSkipsHttpOnEmptyPortfolioUsesOpenLotsEarliestFxDateAndUnwrapsCompletionException() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC);
        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                txRepo, instRepo, marketDataPort, marketDataPort, marketDataPort, fixedClock, txManager);

        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of());
        var emptyVal = service.getValuation(portfolio, TaxMode.NETTO);
        var emptyTimeline = service.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
        var emptyReport = service.getAnnualReport(portfolio, 2026, TaxMode.NETTO);
        assertThat(emptyVal.positions()).isEmpty();
        assertThat(emptyTimeline.points()).isEmpty();
        assertThat(emptyReport.ytdPortfolioValue()).isEqualByComparingTo("0.00");
        org.mockito.Mockito.verifyNoInteractions(marketDataPort);

        Instrument closedEur = sampleInstrument("OLD.DE", InstrumentType.STOCK, Currency.EUR);
        Instrument openUsd = sampleInstrument("NVDA", InstrumentType.STOCK, Currency.USD);
        Transaction buyClosed = sampleTx(portfolio, closedEur.getId(), TransactionType.BUY,
                BigDecimal.ONE, new BigDecimal("100"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2024, 1, 5, 10, 0), null, null, null);
        Transaction sellClosed = sampleTx(portfolio, closedEur.getId(), TransactionType.SELL,
                BigDecimal.ONE, new BigDecimal("120"), Currency.EUR, new BigDecimal("4.30"),
                LocalDateTime.of(2024, 6, 5, 10, 0), null, null, null);
        Transaction buyOpen = sampleTx(portfolio, openUsd.getId(), TransactionType.BUY,
                new BigDecimal("2"), new BigDecimal("100"), Currency.USD, new BigDecimal("4.00"),
                LocalDateTime.of(2025, 3, 20, 10, 0), null, null, null);

        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
                .thenReturn(List.of(buyClosed, sellClosed, buyOpen));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(closedEur, openUsd));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenReturn(Map.of(
                "NVDA", new MarketQuote("NVDA", new BigDecimal("110"), new BigDecimal("105"), "USD", false)));
        when(marketDataPort.getInflation()).thenReturn(
                new InflationSnapshot(new BigDecimal("3.2"), Map.of()));
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "USD:PLN", new FxSeries("USD", "PLN", new BigDecimal("4.05"), new TreeMap<>(Map.of(
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.05"))))));

        var valuation = service.getValuation(portfolio, TaxMode.NETTO);
        assertThat(valuation.positions()).hasSize(1);

        ArgumentCaptor<java.util.Collection<String>> symbolsCaptor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(marketDataPort).getBatchQuotes(symbolsCaptor.capture());
        assertThat(symbolsCaptor.getValue()).containsExactly("NVDA");

        ArgumentCaptor<LocalDate> fxFromCaptor = ArgumentCaptor.forClass(LocalDate.class);
        verify(marketDataPort).getBatchFxHistory(anyCollection(), fxFromCaptor.capture(), any());
        assertThat(fxFromCaptor.getValue()).isEqualTo(LocalDate.of(2025, 3, 10));
        verify(marketDataPort).getInflation();

        when(marketDataPort.getBatchQuotes(anyCollection()))
                .thenThrow(new MarketDataUnavailableException("Market data down"));
        var degraded = service.getValuation(portfolio, TaxMode.NETTO);
        assertThat(degraded.isDegraded()).isTrue();
        assertThat(degraded.positions()).hasSize(1);
        assertThat(degraded.positions().getFirst().isPriceUnavailable()).isTrue();

        org.mockito.Mockito.doReturn(Map.of(
                "NVDA", new MarketQuote("NVDA", new BigDecimal("110"), new BigDecimal("105"), "USD", false)))
                .when(marketDataPort).getBatchQuotes(anyCollection());
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any()))
                .thenThrow(new MarketDataUnavailableException("FX service down"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getValuation(portfolio, TaxMode.NETTO))
                .isExactlyInstanceOf(MarketDataUnavailableException.class)
                .hasMessage("FX service down");
    }

    @Test
    void springCacheable_doesNotCacheDegradedValuation() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Transaction buy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("1"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2026, 1, 10, 10, 0), null, null, null);

        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of(buy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenThrow(new MarketDataUnavailableException("Down"));
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "EUR:PLN", new FxSeries("EUR", "PLN", new BigDecimal("4.25"), new TreeMap<>(Map.of(
                        LocalDate.of(2026, 1, 1), new BigDecimal("4.25"))))));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(new BigDecimal("3.0"), Map.of()));

        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(TransactionRepository.class, () -> txRepo);
            ctx.registerBean(InstrumentRepository.class, () -> instRepo);
            ctx.registerBean(PriceDataPort.class, () -> marketDataPort);
            ctx.registerBean(CurrencyDataPort.class, () -> marketDataPort);
            ctx.registerBean(MarketAnalyticsPort.class, () -> marketDataPort);
            ctx.registerBean(PlatformTransactionManager.class, () -> txManager);
            ctx.register(TestCacheWiringConfig.class);
            ctx.refresh();

            PortfolioAnalyticsService analytics = ctx.getBean(PortfolioAnalyticsService.class);
            PortfolioValuationResponse first = analytics.getValuation(portfolio, TaxMode.NETTO);
            assertThat(first.isDegraded()).isTrue();

            org.mockito.Mockito.doReturn(Map.of(
                    "SXR8.DE", new MarketQuote("SXR8.DE", new BigDecimal("450"), new BigDecimal("445"), "EUR", false)))
                    .when(marketDataPort).getBatchQuotes(anyCollection());

            PortfolioValuationResponse second = analytics.getValuation(portfolio, TaxMode.NETTO);
            assertThat(second.isDegraded()).isFalse();
            verify(marketDataPort, times(2)).getBatchQuotes(anyCollection());
        }
    }

    @Test
    void springCacheable_doesNotCacheDegradedTimelineOrAnnualReport() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Transaction buy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("1"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2026, 1, 10, 10, 0), null, null, null);

        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of(buy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenThrow(new MarketDataUnavailableException("Down"));
        when(marketDataPort.getBatchHistory(anyCollection(), any())).thenReturn(Map.of());
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "EUR:PLN", new FxSeries("EUR", "PLN", new BigDecimal("4.25"), new TreeMap<>(Map.of(
                        LocalDate.of(2026, 1, 1), new BigDecimal("4.25"),
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.25"))))));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(new BigDecimal("3.0"), Map.of()));

        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(TransactionRepository.class, () -> txRepo);
            ctx.registerBean(InstrumentRepository.class, () -> instRepo);
            ctx.registerBean(PriceDataPort.class, () -> marketDataPort);
            ctx.registerBean(CurrencyDataPort.class, () -> marketDataPort);
            ctx.registerBean(MarketAnalyticsPort.class, () -> marketDataPort);
            ctx.registerBean(PlatformTransactionManager.class, () -> txManager);
            ctx.register(TestCacheWiringConfig.class);
            ctx.refresh();

            PortfolioAnalyticsService analytics = ctx.getBean(PortfolioAnalyticsService.class);
            analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            analytics.getAnnualReport(portfolio, 2026, TaxMode.NETTO);

            org.mockito.Mockito.doReturn(Map.of(
                    "SXR8.DE", new MarketQuote("SXR8.DE", new BigDecimal("450"), new BigDecimal("445"), "EUR", false)))
                    .when(marketDataPort).getBatchQuotes(anyCollection());

            PortfolioTimelineResponse recoveredTimeline = analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            AnnualReportResponse recoveredReport = analytics.getAnnualReport(portfolio, 2026, TaxMode.NETTO);

            assertThat(recoveredTimeline.points().getLast().value()).isGreaterThan(new BigDecimal("1500.00"));
            assertThat(recoveredReport.ytdPortfolioValue()).isGreaterThan(new BigDecimal("1500.00"));
            verify(marketDataPort, times(4)).getBatchQuotes(anyCollection());
        }
    }

    @Test
    void springCacheable_doesNotCacheDegradedTimelineOrPriorYearReportWhenBatchHistoryFails() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Transaction buy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("1"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2025, 1, 10, 10, 0), null, null, null);

        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId())).thenReturn(List.of(buy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenReturn(Map.of(
                "SXR8.DE", new MarketQuote("SXR8.DE", new BigDecimal("450"), new BigDecimal("445"), "EUR", false)));
        when(marketDataPort.getBatchHistory(anyCollection(), any()))
                .thenThrow(new MarketDataUnavailableException("History down"));
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "EUR:PLN", new FxSeries("EUR", "PLN", new BigDecimal("4.25"), new TreeMap<>(Map.of(
                        LocalDate.of(2025, 1, 1), new BigDecimal("4.25"),
                        LocalDate.of(2025, 12, 31), new BigDecimal("4.25"),
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.25"))))));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(new BigDecimal("3.0"), Map.of()));

        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(TransactionRepository.class, () -> txRepo);
            ctx.registerBean(InstrumentRepository.class, () -> instRepo);
            ctx.registerBean(PriceDataPort.class, () -> marketDataPort);
            ctx.registerBean(CurrencyDataPort.class, () -> marketDataPort);
            ctx.registerBean(MarketAnalyticsPort.class, () -> marketDataPort);
            ctx.registerBean(PlatformTransactionManager.class, () -> txManager);
            ctx.register(TestCacheWiringConfig.class);
            ctx.refresh();

            PortfolioAnalyticsService analytics = ctx.getBean(PortfolioAnalyticsService.class);

            PortfolioTimelineResponse degradedTimeline =
                    analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            AnnualReportResponse degradedPriorReport =
                    analytics.getAnnualReport(portfolio, 2025, TaxMode.NETTO);

            assertThat(degradedTimeline.isDegraded()).isTrue();
            assertThat(degradedPriorReport.isDegraded()).isTrue();
            verify(marketDataPort, times(1)).getBatchQuotes(anyCollection());

            TreeMap<LocalDate, BigDecimal> prices = new TreeMap<>(Map.of(
                    LocalDate.of(2025, 1, 10), new BigDecimal("400"),
                    LocalDate.of(2025, 12, 31), new BigDecimal("430"),
                    LocalDate.of(2026, 4, 14), new BigDecimal("445")));
            org.mockito.Mockito.doReturn(Map.of(
                    "SXR8.DE", new PriceHistory("SXR8.DE", "EUR", prices)))
                    .when(marketDataPort).getBatchHistory(anyCollection(), any());

            PortfolioTimelineResponse recoveredTimeline =
                    analytics.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
            AnnualReportResponse recoveredPriorReport =
                    analytics.getAnnualReport(portfolio, 2025, TaxMode.NETTO);

            assertThat(recoveredTimeline.isDegraded()).isFalse();
            assertThat(recoveredPriorReport.isDegraded()).isFalse();
            assertThat(recoveredPriorReport.ytdPortfolioValue()).isEqualByComparingTo("1799.48");
            verify(marketDataPort, times(4)).getBatchHistory(anyCollection(), any());
            verify(marketDataPort, times(2)).getBatchQuotes(anyCollection());
        }
    }

    @Test
    void getValuation_fetchesCpiAndNbpRatesForClosedBondPositions() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC);
        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                txRepo, instRepo, marketDataPort, marketDataPort, marketDataPort, fixedClock, txManager);

        Portfolio coiPortfolio = samplePortfolio(UUID.randomUUID());
        Instrument coi = sampleInstrument("PL_BOND", InstrumentType.BOND, Currency.PLN);
        Transaction coiBuy = sampleTx(coiPortfolio, coi.getId(), TransactionType.BUY,
                new BigDecimal("10"), new BigDecimal("100"), Currency.PLN, BigDecimal.ONE,
                LocalDateTime.of(2024, 1, 10, 10, 0), "COI0128",
                new BigDecimal("6.50"), new BigDecimal("1.25"));
        coiBuy.setTermMonths(48);
        Transaction coiSell = sampleTx(coiPortfolio, coi.getId(), TransactionType.SELL,
                new BigDecimal("10"), new BigDecimal("100"), Currency.PLN, BigDecimal.ONE,
                LocalDateTime.of(2026, 3, 1, 10, 0), "COI0128",
                null, null);

        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(coiPortfolio.getId()))
                .thenReturn(List.of(coiBuy, coiSell));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(coi));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(
                new BigDecimal("3.00"),
                Map.of(2024, Map.of(11, new BigDecimal("4.75")))));
        when(marketDataPort.getNbpReferenceRates()).thenReturn(new TreeMap<>());

        PortfolioValuationResponse coiValuation = service.getValuation(coiPortfolio, TaxMode.NETTO);
        verify(marketDataPort, times(1)).getInflation();
        verify(marketDataPort, times(1)).getNbpReferenceRates();
        assertThat(coiValuation.isDegraded()).isFalse();
        assertThat(coiValuation.summary().dividendsTotal()).isEqualByComparingTo("125.00");
        assertThat(coiValuation.summary().taxPaid()).isEqualByComparingTo("23.75");
        assertThat(coiValuation.summary().netProfit()).isEqualByComparingTo("101.25");
        assertThat(coiValuation.summary().xirrPct()).isNotNull().isPositive();

        Portfolio rorPortfolio = samplePortfolio(UUID.randomUUID());
        Instrument ror = sampleInstrument("PL_BOND", InstrumentType.BOND, Currency.PLN);
        Transaction rorBuy = sampleTx(rorPortfolio, ror.getId(), TransactionType.BUY,
                new BigDecimal("10"), new BigDecimal("100"), Currency.PLN, BigDecimal.ONE,
                LocalDateTime.of(2025, 12, 10, 10, 0), "ROR0127",
                new BigDecimal("5.00"), BigDecimal.ZERO);
        rorBuy.setTermMonths(12);
        Transaction rorSell = sampleTx(rorPortfolio, ror.getId(), TransactionType.SELL,
                new BigDecimal("10"), new BigDecimal("100"), Currency.PLN, BigDecimal.ONE,
                LocalDateTime.of(2026, 3, 1, 10, 0), "ROR0127",
                null, null);

        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(rorPortfolio.getId()))
                .thenReturn(List.of(rorBuy, rorSell));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(ror));
        TreeMap<LocalDate, BigDecimal> nbpRates = new TreeMap<>();
        nbpRates.put(LocalDate.of(2025, 12, 1), new BigDecimal("5.00"));
        nbpRates.put(LocalDate.of(2026, 1, 1), new BigDecimal("4.50"));
        nbpRates.put(LocalDate.of(2026, 2, 1), new BigDecimal("4.00"));
        when(marketDataPort.getNbpReferenceRates()).thenReturn(nbpRates);

        PortfolioValuationResponse rorValuation = service.getValuation(rorPortfolio, TaxMode.NETTO);
        verify(marketDataPort, times(2)).getInflation();
        verify(marketDataPort, times(2)).getNbpReferenceRates();
        assertThat(rorValuation.isDegraded()).isFalse();
        assertThat(rorValuation.summary().dividendsTotal())
                .isCloseTo(new BigDecimal("8.07"), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
        assertThat(rorValuation.summary().netProfit())
                .isCloseTo(new BigDecimal("6.54"), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
    }

    @Test
    void redisSerialization_restoresEveryCachedValueType() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        InstrumentRepository instRepo = mock(InstrumentRepository.class);
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        Instrument etf = sampleInstrument("SXR8.DE", InstrumentType.ETF, Currency.EUR);
        Instrument bond = sampleInstrument("PL_BOND", InstrumentType.BOND, Currency.PLN);
        Transaction etfBuy = sampleTx(portfolio, etf.getId(), TransactionType.BUY,
                new BigDecimal("2"), new BigDecimal("400"), Currency.EUR, new BigDecimal("4.20"),
                LocalDateTime.of(2025, 1, 10, 10, 0), null, null, null);
        Transaction bondBuy = sampleTx(portfolio, bond.getId(), TransactionType.BUY,
                new BigDecimal("10"), new BigDecimal("100"), Currency.PLN, BigDecimal.ONE,
                LocalDateTime.of(2025, 2, 10, 10, 0), "COI0229",
                new BigDecimal("6.50"), new BigDecimal("1.25"));

        when(txRepo.findAllByPortfolioIdOrderByExecutedAtAsc(portfolio.getId()))
                .thenReturn(List.of(etfBuy, bondBuy));
        when(instRepo.findAllById(anyCollection())).thenReturn(List.of(etf, bond));
        when(marketDataPort.getBatchQuotes(anyCollection())).thenReturn(Map.of(
                "SXR8.DE", new MarketQuote(
                        "SXR8.DE", new BigDecimal("450"), new BigDecimal("445"), "EUR", false)));
        when(marketDataPort.getBatchHistory(anyCollection(), any())).thenReturn(Map.of(
                "SXR8.DE", new PriceHistory("SXR8.DE", "EUR", new TreeMap<>(Map.of(
                        LocalDate.of(2025, 1, 10), new BigDecimal("400"),
                        LocalDate.of(2025, 12, 31), new BigDecimal("430"),
                        LocalDate.of(2026, 4, 14), new BigDecimal("445"))))));
        when(marketDataPort.getBatchFxHistory(anyCollection(), any(), any())).thenReturn(Map.of(
                "EUR:PLN", new FxSeries("EUR", "PLN", new BigDecimal("4.25"), new TreeMap<>(Map.of(
                        LocalDate.of(2025, 1, 1), new BigDecimal("4.20"),
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.25"))))));
        when(marketDataPort.getInflation()).thenReturn(new InflationSnapshot(
                new BigDecimal("3.0"), Map.of(2025, Map.of(12, new BigDecimal("3.1")))));
        when(marketDataPort.getNbpReferenceRates()).thenReturn(new TreeMap<>());

        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                txRepo, instRepo, marketDataPort, marketDataPort, marketDataPort,
                Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC), txManager);

        PortfolioValuationResponse valuation = service.getValuation(portfolio, TaxMode.NETTO);
        PortfolioTimelineResponse timeline = service.getTimeline(portfolio, Timeframe.YTD, TaxMode.NETTO);
        AnnualReportResponse report = service.getAnnualReport(portfolio, 2025, TaxMode.NETTO);
        assertThat(valuation.positions()).hasSize(2);
        assertThat(valuation.positions()).allSatisfy(p -> assertThat(p.subPositions()).isNotEmpty());
        assertThat(timeline.points()).isNotEmpty();
        assertThat(report.months()).isNotEmpty();

        ProjectionResponse projection = new ProjectionResponse(
                List.of(new ProjectionResponse.ProjectionPointDto(
                        0, LocalDate.of(2026, 4, 15), new BigDecimal("1.10"),
                        new BigDecimal("2.20"), new BigDecimal("3.30"), new BigDecimal("1.00"))),
                List.of("proxy"),
                new ProjectionResponse.ProjectionSummaryDto(
                        new BigDecimal("1.10"), new BigDecimal("2.20"), new BigDecimal("3.30"),
                        new BigDecimal("1.00"), null));
        List<InstrumentResponse> search = new ArrayList<>(List.of(
                new InstrumentResponse(null, "SXR8.DE", "iShares", InstrumentType.ETF, Currency.EUR)));

        RedisCacheManager manager = (RedisCacheManager)
                new CacheConfig().redisCacheManager(mock(RedisConnectionFactory.class));
        manager.afterPropertiesSet();

        assertRoundTrip(manager, CacheConfig.CACHE_EXCHANGE_RATES_SPOT, new BigDecimal("4.2500"));
        assertRoundTrip(manager, CacheConfig.CACHE_EXCHANGE_RATES_HISTORICAL, new BigDecimal("4"));
        assertRoundTrip(manager, CacheConfig.CACHE_INSTRUMENT_SEARCH, search);
        assertRoundTrip(manager, CacheConfig.CACHE_INSTRUMENT_SEARCH, new ArrayList<>(List.of(
                new ExternalInstrument("SXR8.DE", "iShares", "ETF", "EUR"))));
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_VALUATION, valuation);
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_TIMELINE, timeline);
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_REPORT, report);
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_PROJECTION, projection);

        Portfolio empty = samplePortfolio(UUID.randomUUID());
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_VALUATION,
                service.getValuation(empty, TaxMode.NETTO));
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_TIMELINE,
                service.getTimeline(empty, Timeframe.YTD, TaxMode.NETTO));
        assertRoundTrip(manager, CacheConfig.CACHE_PORTFOLIO_REPORT,
                service.getAnnualReport(empty, 2025, TaxMode.NETTO));
    }

    private static void assertRoundTrip(RedisCacheManager manager, String cacheName, Object value) {
        var pair = manager.getCacheConfigurations().get(cacheName).getValueSerializationPair();
        Object restored = pair.read(pair.write(value));
        assertThat(restored).as(cacheName).isExactlyInstanceOf(value.getClass()).isEqualTo(value);
    }

    @Test
    @SuppressWarnings("unchecked")
    void projectionReadsValuationThroughProxyAndSendsPortfolioBaseCurrency() {
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PortfolioAnalyticsService proxy = mock(PortfolioAnalyticsService.class);
        org.springframework.beans.factory.ObjectProvider<PortfolioAnalyticsService> provider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.getIfAvailable(any())).thenReturn(proxy);
        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        portfolio.setBaseCurrency(Currency.EUR);
        when(proxy.getValuation(portfolio, TaxMode.NETTO)).thenReturn(
                new pl.investassist.portfolio.dto.response.PortfolioValuationResponse(
                        portfolio.getId(), "EUR", TaxMode.NETTO, null, List.of(), null));
        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                mock(TransactionRepository.class), mock(InstrumentRepository.class),
                marketDataPort, marketDataPort, marketDataPort,
                Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC),
                mock(PlatformTransactionManager.class), provider);

        service.getProjection(portfolio, mock(pl.investassist.portfolio.dto.request.ProjectionRequest.class,
                invocation -> switch (invocation.getMethod().getName()) {
                    case "effectiveTaxMode" -> TaxMode.NETTO;
                    default -> org.mockito.Mockito.RETURNS_DEFAULTS.answer(invocation);
                }));

        ArgumentCaptor<MonteCarloRequest> request =
                ArgumentCaptor.forClass(MonteCarloRequest.class);
        verify(marketDataPort).runMonteCarlo(request.capture());
        assertThat(request.getValue().baseCurrency()).isEqualTo("EUR");
        verify(proxy).getValuation(portfolio, TaxMode.NETTO);
    }

    @Test
    @SuppressWarnings("unchecked")
    void projectionCapsHoldingsAndWarnsAboutIt() {
        TestMarketDataPorts marketDataPort = mock(TestMarketDataPorts.class);
        PortfolioAnalyticsService proxy = mock(PortfolioAnalyticsService.class);
        org.springframework.beans.factory.ObjectProvider<PortfolioAnalyticsService> provider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.getIfAvailable(any())).thenReturn(proxy);
        Portfolio portfolio = samplePortfolio(UUID.randomUUID());
        var seed = mock(pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ProjectionSeedDto.class);
        var weight = mock(
                pl.investassist.portfolio.dto.response.PortfolioValuationResponse.EquityWeightDto.class);
        when(weight.symbol()).thenReturn("S");
        when(weight.valueBase()).thenReturn(new BigDecimal("100"));
        when(weight.weightPct()).thenReturn(new BigDecimal("1.96"));
        when(seed.equityWeights()).thenReturn(java.util.Collections.nCopies(51, weight));
        when(proxy.getValuation(portfolio, TaxMode.NETTO)).thenReturn(
                new pl.investassist.portfolio.dto.response.PortfolioValuationResponse(
                        portfolio.getId(), "PLN", TaxMode.NETTO, null, List.of(), seed));
        when(marketDataPort.runMonteCarlo(any())).thenReturn(
                new pl.investassist.marketdata.dto.ProjectionResponse(List.of(), List.of(), null));
        PortfolioAnalyticsService service = new PortfolioAnalyticsService(
                mock(TransactionRepository.class), mock(InstrumentRepository.class),
                marketDataPort, marketDataPort, marketDataPort,
                Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC),
                mock(PlatformTransactionManager.class), provider);

        var projection = service.getProjection(portfolio, mock(
                pl.investassist.portfolio.dto.request.ProjectionRequest.class,
                invocation -> switch (invocation.getMethod().getName()) {
                    case "effectiveTaxMode" -> TaxMode.NETTO;
                    default -> org.mockito.Mockito.RETURNS_DEFAULTS.answer(invocation);
                }));

        ArgumentCaptor<MonteCarloRequest> sent =
                ArgumentCaptor.forClass(MonteCarloRequest.class);
        verify(marketDataPort).runMonteCarlo(sent.capture());
        assertThat(sent.getValue().equityHoldings()).hasSize(50);
        assertThat(projection.proxyWarnings()).singleElement().asString().contains("50 largest of 51");
    }

    @Test
    void valuationWithUnavailableCpiIsDegraded() {
        var position = mock(
                pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationPositionDto.class);
        when(position.isCpiUnavailable()).thenReturn(true);

        assertThat(new pl.investassist.portfolio.dto.response.PortfolioValuationResponse(
                UUID.randomUUID(), "PLN", TaxMode.NETTO, null, List.of(position), null).isDegraded()).isTrue();
    }

    @Configuration
    @EnableCaching
    @Import(CacheConfig.class)
    static class TestCacheWiringConfig {

        // Replaces the Redis manager so cache behaviour is testable without a server
        @Bean
        CacheManager redisCacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        PortfolioCacheService portfolioCacheService() {
            return new PortfolioCacheService(null);
        }

        @Bean
        PortfolioAnalyticsService portfolioAnalyticsService(
                TransactionRepository transactionRepository,
                InstrumentRepository instrumentRepository,
                PriceDataPort priceDataPort,
                CurrencyDataPort currencyDataPort,
                MarketAnalyticsPort marketAnalyticsPort,
                PlatformTransactionManager transactionManager) {
            Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC);
            return new PortfolioAnalyticsService(
                    transactionRepository, instrumentRepository,
                    priceDataPort, currencyDataPort, marketAnalyticsPort, fixedClock, transactionManager);
        }
    }

    private static Portfolio samplePortfolio(UUID portfolioId) {
        Portfolio p = new Portfolio();
        p.setId(portfolioId);
        p.setUserId(UUID.randomUUID());
        p.setName("Cache Test");
        p.setBaseCurrency(Currency.PLN);
        return p;
    }

    private static Instrument sampleInstrument(String symbol, InstrumentType type, Currency currency) {
        Instrument inst = new Instrument();
        inst.setId(UUID.randomUUID());
        inst.setSymbol(symbol);
        inst.setName(symbol);
        inst.setType(type);
        inst.setCurrency(currency);
        return inst;
    }

    private static Transaction sampleTx(
            Portfolio portfolio,
            UUID instrumentId,
            TransactionType type,
            BigDecimal qty,
            BigDecimal price,
            Currency currency,
            BigDecimal fxToBase,
            LocalDateTime executedAt,
            String seriesName,
            BigDecimal bondRate,
            BigDecimal bondMargin) {
        Transaction tx = new Transaction();
        tx.setId(UUID.randomUUID());
        tx.setPortfolio(portfolio);
        tx.setInstrumentId(instrumentId);
        tx.setTransactionType(type);
        tx.setQuantity(qty);
        tx.setPrice(price);
        tx.setCommission(BigDecimal.ZERO);
        tx.setCurrency(currency);
        tx.setExchangeRate(BigDecimal.ONE);
        tx.setExchangeRateToBase(fxToBase);
        tx.setBaseAmount(qty.multiply(price).multiply(fxToBase));
        tx.setExecutedAt(executedAt);
        tx.setSeriesName(seriesName);
        tx.setBondRate(bondRate);
        tx.setBondMargin(bondMargin);
        tx.setTermMonths(seriesName != null ? 120 : null);
        return tx;
    }
}
