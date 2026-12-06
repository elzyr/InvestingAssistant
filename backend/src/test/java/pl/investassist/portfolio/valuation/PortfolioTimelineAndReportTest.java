package pl.investassist.portfolio.valuation;

import org.junit.jupiter.api.Test;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.portfolio.dto.response.AnnualReportResponse;
import pl.investassist.portfolio.dto.response.AnnualReportResponse.MonthStatus;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.service.PortfolioCacheService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PortfolioTimelineAndReportTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 4, 15, 14, 0);

    @Test
    void timelineTodayPointMatchesValuationSummaryAndGroupsTopContributors() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument sxr8 = new Instrument();
        sxr8.setId(UUID.randomUUID());
        sxr8.setSymbol("SXR8.DE");
        sxr8.setName("S&P 500");
        sxr8.setType(InstrumentType.ETF);
        sxr8.setCurrency(Currency.EUR);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(sxr8.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("1"));
        buy.setPrice(new BigDecimal("400"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.EUR);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setExchangeRateToBase(new BigDecimal("4.20"));
        buy.setBaseAmount(new BigDecimal("1680"));
        buy.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("SXR8.DE", 450.0, 445.0, "EUR")
                .withHistory("SXR8.DE", "EUR", Map.of(
                        LocalDate.of(2026, 1, 10), new BigDecimal("400"),
                        LocalDate.of(2026, 2, 15), new BigDecimal("420"),
                        LocalDate.of(2026, 3, 15), new BigDecimal("435")))
                .withFx("EUR", "PLN", 4.30, Map.of(
                        LocalDate.of(2026, 1, 10), new BigDecimal("4.20"),
                        LocalDate.of(2026, 2, 15), new BigDecimal("4.25"),
                        LocalDate.of(2026, 4, 15), new BigDecimal("4.30")));

        var quotes = market.getBatchQuotes(List.of("SXR8.DE"));
        var histories = market.getBatchHistory(List.of("SXR8.DE"), LocalDate.of(2026, 1, 1));
        var fxSeries = market.getBatchFxHistory(
                List.of(new pl.investassist.marketdata.model.CurrencyPair("EUR", "PLN")),
                LocalDate.of(2026, 1, 1), NOW.toLocalDate());

        PortfolioValuationResponse val = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(sxr8.getId(), sxr8))
                        .quotes(quotes)
                        .fx(fxSeries)
                        .cpi(new BigDecimal("3.6"))
                        .now(NOW)
                        .build());

        PortfolioTimelineResponse timeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(sxr8.getId(), sxr8))
                        .quotes(quotes)
                        .histories(histories)
                        .fx(fxSeries)
                        .cpi(new BigDecimal("3.6"))
                        .now(NOW)
                        .build(), Timeframe.YTD);

        assertThat(timeline.points()).isNotEmpty();
        var todayPoint = timeline.points().getLast();
        assertThat(todayPoint.date()).isEqualTo(NOW.toLocalDate());
        assertThat(todayPoint.value()).isEqualByComparingTo(val.summary().totalValue());
        assertThat(todayPoint.invested()).isEqualByComparingTo(val.summary().totalInvested());
        assertThat(todayPoint.netProfit()).isEqualByComparingTo(val.summary().netProfit());
        assertThat(timeline.contributors()).hasSize(1);
        assertThat(timeline.contributors().getFirst().symbol()).isEqualTo("SXR8.DE");
    }

    @Test
    void timelineIsDegradedWhenPastPricesAreMissingEvenWithLiveQuote() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument etf = new Instrument();
        etf.setId(UUID.randomUUID());
        etf.setSymbol("ETF.WA");
        etf.setName("ETF");
        etf.setType(InstrumentType.ETF);
        etf.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(etf.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(BigDecimal.ONE);
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("100"));
        buy.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("ETF.WA", 120.0, 118.0, "PLN")
                .withHistory("ETF.WA", "PLN", Map.of(LocalDate.of(2026, 3, 1), new BigDecimal("110")));

        PortfolioTimelineResponse timeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(etf.getId(), etf))
                        .quotes(market.getBatchQuotes(List.of("ETF.WA")))
                        .histories(market.getBatchHistory(List.of("ETF.WA"), LocalDate.of(2026, 1, 1)))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build(), Timeframe.YTD);

        assertThat(timeline.degraded()).isTrue();
    }

    @Test
    void annualReportGeneratesMonthlyStatusesCategoryBreakdownAndInflationFallback() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument etf = new Instrument();
        etf.setId(UUID.randomUUID());
        etf.setSymbol("SXR8.DE");
        etf.setName("S&P 500");
        etf.setType(InstrumentType.ETF);
        etf.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(etf.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("10"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("1000"));
        buy.setExecutedAt(LocalDateTime.of(2026, 2, 10, 9, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("SXR8.DE", 120.0, 118.0, "PLN")
                .withHistory("SXR8.DE", "PLN", Map.of(
                        LocalDate.of(2026, 2, 28), new BigDecimal("105"),
                        LocalDate.of(2026, 3, 31), new BigDecimal("112")))
                .withMonthlyCpi(2026, 2, 3.8)
                .withMonthlyCpi(2026, 3, 3.6);

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(etf.getId(), etf))
                        .quotes(market.getBatchQuotes(List.of("SXR8.DE")))
                        .histories(market.getBatchHistory(List.of("SXR8.DE"), LocalDate.of(2026, 1, 1)))
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        assertThat(report.months()).hasSize(12);
        assertThat(report.months().get(0).status()).isEqualTo(MonthStatus.BEFORE_PORTFOLIO);
        assertThat(report.months().get(1).status()).isEqualTo(MonthStatus.RECORDED);
        assertThat(report.months().get(1).cpiInflation()).isEqualByComparingTo("3.8");
        assertThat(report.months().get(3).status()).isEqualTo(MonthStatus.RECORDED);
        assertThat(report.months().get(3).portfolioValue()).isEqualByComparingTo("1162.00");
        assertThat(report.months().get(4).status()).isEqualTo(MonthStatus.FUTURE);
        assertThat(report.ytdProfitNet()).isEqualByComparingTo("162.00");
        assertThat(report.ytdTwrPct()).isEqualByComparingTo("16.20");
    }

    @Test
    void annualReportMultiYearUsesDec31BaselineForJanuaryMomAndYtdTwr() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument etf = new Instrument();
        etf.setId(UUID.randomUUID());
        etf.setSymbol("SXR8.DE");
        etf.setName("S&P 500");
        etf.setType(InstrumentType.ETF);
        etf.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(etf.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("10"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("1000"));
        buy.setExecutedAt(LocalDateTime.of(2025, 6, 15, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("SXR8.DE", 121.0, 121.0, "PLN")
                .withHistory("SXR8.DE", "PLN", Map.of(
                        LocalDate.of(2025, 12, 31), new BigDecimal("110"),
                        LocalDate.of(2026, 1, 31), new BigDecimal("121"),
                        LocalDate.of(2026, 2, 28), new BigDecimal("121"),
                        LocalDate.of(2026, 3, 31), new BigDecimal("121")));

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(etf.getId(), etf))
                        .quotes(market.getBatchQuotes(List.of("SXR8.DE")))
                        .histories(market.getBatchHistory(List.of("SXR8.DE"), LocalDate.of(2025, 12, 20)))
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        var jan = report.months().getFirst();
        assertThat(jan.status()).isEqualTo(MonthStatus.RECORDED);
        assertThat(jan.portfolioValue()).isEqualByComparingTo("1170.10");
        assertThat(jan.profitNet()).isEqualByComparingTo("170.10");
        assertThat(jan.profitNetMom()).isEqualByComparingTo("89.10");
        assertThat(jan.returnNetMomPct()).isEqualByComparingTo("8.24");
        assertThat(report.ytdTwrPct()).isEqualByComparingTo("8.24");
    }

    @Test
    void fullProfitableSellKeepsPositiveTwrAcrossTimelineAndAnnualReport() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument stock = new Instrument();
        stock.setId(UUID.randomUUID());
        stock.setSymbol("CDR.WA");
        stock.setName("CD Projekt");
        stock.setType(InstrumentType.STOCK);
        stock.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(stock.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("10"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("1000"));
        buy.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));

        Transaction sellAll = new Transaction();
        sellAll.setId(UUID.randomUUID());
        sellAll.setPortfolio(p);
        sellAll.setInstrumentId(stock.getId());
        sellAll.setTransactionType(TransactionType.SELL);
        sellAll.setQuantity(new BigDecimal("10"));
        sellAll.setPrice(new BigDecimal("120"));
        sellAll.setCommission(BigDecimal.ZERO);
        sellAll.setCurrency(Currency.PLN);
        sellAll.setExchangeRate(BigDecimal.ONE);
        sellAll.setBaseAmount(new BigDecimal("1200"));
        sellAll.setExecutedAt(LocalDateTime.of(2026, 3, 15, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("CDR.WA", 120.0, 120.0, "PLN")
                .withHistory("CDR.WA", "PLN", Map.of(
                        LocalDate.of(2026, 1, 31), new BigDecimal("110"),
                        LocalDate.of(2026, 2, 28), new BigDecimal("120")));

        var instMap = Map.of(stock.getId(), stock);
        var txs = List.of(buy, sellAll);
        var quotes = market.getBatchQuotes(List.of("CDR.WA"));
        var histories = market.getBatchHistory(List.of("CDR.WA"), LocalDate.of(2026, 1, 1));

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, txs)
                        .instruments(instMap)
                        .quotes(quotes)
                        .histories(histories)
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        assertThat(report.ytdPortfolioValue()).isEqualByComparingTo("0.00");
        assertThat(report.ytdProfitNet()).isEqualByComparingTo("162.00");
        assertThat(report.ytdTwrPct()).isEqualByComparingTo("16.20");
    }

    @Test
    void annualReportBelkaDoesNotNetWinnerAgainstLoserInSameCategory() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument winner = new Instrument();
        winner.setId(UUID.randomUUID());
        winner.setSymbol("PKO.WA");
        winner.setName("PKO BP");
        winner.setType(InstrumentType.STOCK);
        winner.setCurrency(Currency.PLN);

        Instrument loser = new Instrument();
        loser.setId(UUID.randomUUID());
        loser.setSymbol("CDR.WA");
        loser.setName("CD Projekt");
        loser.setType(InstrumentType.STOCK);
        loser.setCurrency(Currency.PLN);

        Transaction buyWin = new Transaction();
        buyWin.setId(UUID.randomUUID());
        buyWin.setPortfolio(p);
        buyWin.setInstrumentId(winner.getId());
        buyWin.setTransactionType(TransactionType.BUY);
        buyWin.setQuantity(new BigDecimal("10"));
        buyWin.setPrice(new BigDecimal("100"));
        buyWin.setCommission(BigDecimal.ZERO);
        buyWin.setCurrency(Currency.PLN);
        buyWin.setExchangeRate(BigDecimal.ONE);
        buyWin.setBaseAmount(new BigDecimal("1000"));
        buyWin.setExecutedAt(LocalDateTime.of(2026, 4, 1, 10, 0));

        Transaction buyLose = new Transaction();
        buyLose.setId(UUID.randomUUID());
        buyLose.setPortfolio(p);
        buyLose.setInstrumentId(loser.getId());
        buyLose.setTransactionType(TransactionType.BUY);
        buyLose.setQuantity(new BigDecimal("10"));
        buyLose.setPrice(new BigDecimal("100"));
        buyLose.setCommission(BigDecimal.ZERO);
        buyLose.setCurrency(Currency.PLN);
        buyLose.setExchangeRate(BigDecimal.ONE);
        buyLose.setBaseAmount(new BigDecimal("1000"));
        buyLose.setExecutedAt(LocalDateTime.of(2026, 4, 1, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("PKO.WA", 120.0, 120.0, "PLN")
                .withQuote("CDR.WA", 80.0, 80.0, "PLN");

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buyWin, buyLose))
                        .instruments(Map.of(winner.getId(), winner, loser.getId(), loser))
                        .quotes(market.getBatchQuotes(List.of("PKO.WA", "CDR.WA")))
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        var april = report.months().get(3);
        assertThat(april.profitGross()).isEqualByComparingTo("0.00");
        assertThat(april.profitNet()).isEqualByComparingTo("0.00");
        assertThat(april.breakdown()).hasSize(1);
        assertThat(april.breakdown().getFirst().profitGross()).isEqualByComparingTo("0.00");
    }

    @Test
    void cacheServiceBumpsPortfolioVersionOnEvict() {
        PortfolioCacheService service = new PortfolioCacheService(null);
        UUID portfolioId = UUID.randomUUID();

        String initialVersion = service.versionOf(portfolioId);
        assertThat(initialVersion).isEqualTo("0");

        service.evictPortfolio(portfolioId);
        String nextVersion = service.versionOf(portfolioId);
        assertThat(nextVersion).isEqualTo("1");
    }

    @Test
    void annualReportComputesRealProfitPctFromDisplayValueAfterPartialSaleAndHasContinuousYears() {
        Portfolio pf = new Portfolio();
        pf.setId(UUID.randomUUID());
        pf.setName("Report PF");
        pf.setBaseCurrency(Currency.PLN);

        Instrument pkn = new Instrument();
        pkn.setId(UUID.randomUUID());
        pkn.setSymbol("PKN.WA");
        pkn.setName("Orlen");
        pkn.setType(InstrumentType.STOCK);
        pkn.setCurrency(Currency.PLN);

        LocalDateTime buyDate = LocalDateTime.of(2023, 1, 10, 10, 0);
        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(pf);
        buy.setInstrumentId(pkn.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("10"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("1000"));
        buy.setExchangeRateToBase(BigDecimal.ONE);
        buy.setExecutedAt(buyDate);

        Transaction partialSell = new Transaction();
        partialSell.setId(UUID.randomUUID());
        partialSell.setPortfolio(pf);
        partialSell.setInstrumentId(pkn.getId());
        partialSell.setTransactionType(TransactionType.SELL);
        partialSell.setQuantity(new BigDecimal("5"));
        partialSell.setPrice(new BigDecimal("200"));
        partialSell.setCommission(BigDecimal.ZERO);
        partialSell.setCurrency(Currency.PLN);
        partialSell.setExchangeRate(BigDecimal.ONE);
        partialSell.setBaseAmount(new BigDecimal("1000"));
        partialSell.setExchangeRateToBase(BigDecimal.ONE);
        partialSell.setExecutedAt(LocalDateTime.of(2026, 1, 15, 10, 0));

        Map<String, pl.investassist.marketdata.model.MarketQuote> quotes = Map.of(
                "PKN.WA", new pl.investassist.marketdata.model.MarketQuote("PKN.WA", new BigDecimal("200"), new BigDecimal("200"), "PLN", false));
        Map<String, pl.investassist.marketdata.model.PriceHistory> histories = Map.of(
                "PKN.WA", new pl.investassist.marketdata.model.PriceHistory("PKN.WA", "PLN", new java.util.TreeMap<>(Map.of(
                        LocalDate.of(2025, 12, 31), new BigDecimal("200"),
                        LocalDate.of(2026, 6, 15), new BigDecimal("200")))));
        Map<Integer, Map<Integer, BigDecimal>> fullMonthly = new java.util.HashMap<>();
        for (int y = 2023; y <= 2026; y++) {
            Map<Integer, BigDecimal> monthsMap = new java.util.HashMap<>();
            for (int m = 1; m <= 12; m++) {
                monthsMap.put(m, new BigDecimal("4.0"));
            }
            fullMonthly.put(y, monthsMap);
        }
        pl.investassist.marketdata.model.InflationSnapshot inflation =
                new pl.investassist.marketdata.model.InflationSnapshot(new BigDecimal("4.0"), fullMonthly);

        LocalDateTime now = LocalDateTime.of(2026, 6, 15, 12, 0);
        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(pf, List.of(buy, partialSell))
                        .instruments(Map.of(pkn.getId(), pkn))
                        .quotes(quotes)
                        .histories(histories)
                        .inflation(inflation)
                        .now(now)
                        .build(), 2026);

        assertThat(report.availableYears()).containsExactly(2026, 2025, 2024, 2023);

        AnnualReportResponse.MonthlyReportDto june = report.months().get(5);
        assertThat(june.status()).isEqualTo(AnnualReportResponse.MonthStatus.RECORDED);
        assertThat(june.portfolioValue()).isEqualByComparingTo("905.00");

        Double expectedHurdle = InflationHurdle.cpiPath(
                List.of(
                        new CashFlow(-1000.0, buyDate),
                        new CashFlow(1000.0, partialSell.getExecutedAt()),
                        new CashFlow(-95.0, partialSell.getExecutedAt())),
                fullMonthly,
                now);
        assertThat(expectedHurdle).isNotNull().isPositive();
        BigDecimal expectedRealPct = Rounding.fromDouble((905.0 / expectedHurdle - 1.0) * 100.0, 2);
        assertThat(june.realProfitPct()).isEqualByComparingTo(expectedRealPct);
        assertThat(june.positions()).hasSize(1);
        assertThat(june.positions().getFirst().symbol()).isEqualTo("PKN.WA");
        assertThat(june.positions().getFirst().profitNet()).isEqualByComparingTo("810.00");
        assertThat(june.positions().getFirst().profitNetMom()).isEqualByComparingTo(june.profitNetMom());
    }

    @Test
    void annualReportIncludesRequestedFutureYearUpTo2100AndDistinguishesTrancheStockFromBond() {
        Portfolio pf = new Portfolio();
        pf.setId(UUID.randomUUID());
        pf.setName("Mix PF");
        pf.setBaseCurrency(Currency.PLN);

        Instrument pkn = new Instrument();
        pkn.setId(UUID.randomUUID());
        pkn.setSymbol("PKN.WA");
        pkn.setName("Orlen");
        pkn.setType(InstrumentType.STOCK);
        pkn.setCurrency(Currency.PLN);

        Transaction buyStockWithTranche = new Transaction();
        buyStockWithTranche.setId(UUID.randomUUID());
        buyStockWithTranche.setPortfolio(pf);
        buyStockWithTranche.setInstrumentId(pkn.getId());
        buyStockWithTranche.setTransactionType(TransactionType.BUY);
        buyStockWithTranche.setQuantity(new BigDecimal("5"));
        buyStockWithTranche.setPrice(new BigDecimal("100"));
        buyStockWithTranche.setCommission(BigDecimal.ZERO);
        buyStockWithTranche.setCurrency(Currency.PLN);
        buyStockWithTranche.setExchangeRate(BigDecimal.ONE);
        buyStockWithTranche.setBaseAmount(new BigDecimal("500"));
        buyStockWithTranche.setExchangeRateToBase(BigDecimal.ONE);
        buyStockWithTranche.setSeriesName("TRANCHE-A");
        buyStockWithTranche.setExecutedAt(LocalDateTime.of(2025, 1, 10, 10, 0));

        AnnualReportResponse futureReport = AnnualReportEngine.build(
                ValuationFixtures.input(pf, List.of(buyStockWithTranche))
                        .instruments(Map.of(pkn.getId(), pkn))
                        .quotes(Map.of("PKN.WA", new pl.investassist.marketdata.model.MarketQuote(
                        "PKN.WA", new BigDecimal("110"), new BigDecimal("110"), "PLN", false)))
                        .inflation(new pl.investassist.marketdata.model.InflationSnapshot(null, Map.of()))
                        .now(NOW)
                        .build(), 2030);

        assertThat(futureReport.availableYears()).contains(2030, 2026, 2025);
        assertThat(futureReport.months()).allMatch(m -> m.status() == MonthStatus.FUTURE);

        PortfolioValuationResponse valuation = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyStockWithTranche))
                        .instruments(Map.of(pkn.getId(), pkn))
                        .quotes(Map.of("PKN.WA", new pl.investassist.marketdata.model.MarketQuote(
                        "PKN.WA", new BigDecimal("110"), new BigDecimal("110"), "PLN", false)))
                        .now(NOW)
                        .build());
        assertThat(valuation.positions()).hasSize(1);
        assertThat(valuation.positions().getFirst().category()).isEqualTo("STOCK");
        assertThat(valuation.positions().getFirst().bondFamily()).isNull();
    }

    @Test
    void annualTwr_usesUnroundedMonthEndValues() {
        Portfolio portfolio = ValuationFixtures.portfolio(Currency.PLN);
        Instrument stock = ValuationFixtures.instrument("TINY.WA", "Tiny", InstrumentType.STOCK, Currency.PLN);
        Transaction buy = ValuationFixtures.transaction(
                portfolio, stock.getId(), TransactionType.BUY, 1, 1.0, Currency.PLN, 1.0, 1.0,
                LocalDateTime.of(2026, 1, 2, 10, 0));
        FakeMarketDataPort market = new FakeMarketDataPort().withQuote("TINY.WA", 1.0049, 1.0, "PLN");

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(portfolio, List.of(buy))
                        .instruments(Map.of(stock.getId(), stock))
                        .quotes(market.getBatchQuotes(List.of("TINY.WA")))
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build(), 2026);

        assertThat(report.ytdTwrPct()).isEqualByComparingTo("0.49");
    }

    @Test
    void twr_splitsOnExactTransactionDatesAndTreatsWipeoutAsMinus100() {
        double wipeout = ValuationFixtures.twr(
                new double[] {100.0, 0.0, 0.0});
        assertThat(wipeout).isCloseTo(-1.0, org.assertj.core.data.Offset.offset(1e-9));

        double noDietz = ValuationFixtures.twr(
                new double[] {100.0, 150.0, 200.0});
        assertThat(noDietz).isCloseTo(-0.5, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void annualReport_isolatesCalendarYearYtdFromPriorYearBaseline() {
        Portfolio pf = new Portfolio();
        pf.setId(UUID.randomUUID());
        pf.setUserId(UUID.randomUUID());
        pf.setBaseCurrency(Currency.PLN);

        Instrument etf = new Instrument();
        etf.setId(UUID.randomUUID());
        etf.setSymbol("VUAA.DE");
        etf.setName("Vanguard S&P 500");
        etf.setType(InstrumentType.ETF);
        etf.setCurrency(Currency.PLN);

        Transaction buy2025 = new Transaction();
        buy2025.setId(UUID.randomUUID());
        buy2025.setPortfolio(pf);
        buy2025.setInstrumentId(etf.getId());
        buy2025.setTransactionType(TransactionType.BUY);
        buy2025.setQuantity(new BigDecimal("10"));
        buy2025.setPrice(new BigDecimal("100"));
        buy2025.setCommission(BigDecimal.ZERO);
        buy2025.setCurrency(Currency.PLN);
        buy2025.setExchangeRate(BigDecimal.ONE);
        buy2025.setBaseAmount(new BigDecimal("1000"));
        buy2025.setExchangeRateToBase(BigDecimal.ONE);
        buy2025.setExecutedAt(LocalDateTime.of(2025, 11, 1, 10, 0));

        java.util.NavigableMap<LocalDate, BigDecimal> prices = new java.util.TreeMap<>();
        prices.put(LocalDate.of(2025, 11, 1), new BigDecimal("100"));
        prices.put(LocalDate.of(2025, 12, 31), new BigDecimal("120"));
        prices.put(LocalDate.of(2026, 6, 30), new BigDecimal("120"));
        pl.investassist.marketdata.model.PriceHistory history =
                new pl.investassist.marketdata.model.PriceHistory("VUAA.DE", "PLN", prices);
        pl.investassist.marketdata.model.MarketQuote quote =
                new pl.investassist.marketdata.model.MarketQuote(
                        "VUAA.DE", new BigDecimal("120"), new BigDecimal("120"), "PLN", false);

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(pf, List.of(buy2025))
                        .instruments(Map.of(etf.getId(), etf))
                        .quotes(Map.of("VUAA.DE", quote))
                        .histories(Map.of("VUAA.DE", history))
                        .inflation(new pl.investassist.marketdata.model.InflationSnapshot(
                        new BigDecimal("3.0"), Map.of(2026, Map.of(6, new BigDecimal("3.0")))))
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build(), 2026);

        assertThat(report.ytdProfitGross()).isEqualByComparingTo("0.00");
        assertThat(report.ytdProfitNet()).isEqualByComparingTo("0.00");
        assertThat(report.ytdReturnNetPct()).isEqualByComparingTo("0.00");
    }

    @Test
    void cpiPathHurdle_usesMonthlyCpiPathAcrossAllExternalCashFlowsAndReturnsNullWhenCpiMissing() {
        List<CashFlow> flows = List.of(
                new CashFlow(-1000.0, LocalDateTime.of(2025, 1, 1, 0, 0)));
        Map<Integer, Map<Integer, BigDecimal>> partialCpi = Map.of(2025, Map.of(1, new BigDecimal("4.0")));
        assertThat(InflationHurdle.cpiPath(
                flows, partialCpi, LocalDateTime.of(2025, 4, 1, 0, 0))).isNull();

        Map<Integer, Map<Integer, BigDecimal>> fullCpi = Map.of(
                2025, Map.of(
                        1, new BigDecimal("12.0"),
                        2, new BigDecimal("12.0"),
                        3, new BigDecimal("12.0")));
        Double hurdle = InflationHurdle.cpiPath(
                flows, fullCpi, LocalDateTime.of(2025, 3, 1, 0, 0));
        assertThat(hurdle).isNotNull().isGreaterThan(1015.0).isLessThan(1025.0);

        List<InflationHurdle.CostLot> lots = List.of(
                new InflationHurdle.CostLot(1000.0, LocalDateTime.of(2025, 1, 1, 0, 0)));
        InflationHurdle.RealReturn fallbackMetrics = InflationHurdle.realReturn(
                InflationHurdle.compute(flows, lots, partialCpi, 4.0, LocalDateTime.of(2025, 3, 1, 0, 0)),
                1100.0, 4.0, 0.10);
        assertThat(fallbackMetrics).isNotNull();
        assertThat(fallbackMetrics.realProfitAmount()).isGreaterThan(0.0);
    }

    @Test
    void twr_handlesLargeDcaDepositWithoutFalseTotalWipeout() {
        double twr = ValuationFixtures.twr(
                new double[] {1000.0, 9900.0, 10000.0});
        assertThat(twr).isGreaterThan(-0.5).isLessThan(0.0);
        assertThat(twr).isCloseTo(-0.10, org.assertj.core.data.Offset.offset(0.05));
    }

    @Test
    void stepValuator_includesCompletedBondCouponsAndTaxConsistentlyInTimelineAndReport() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument coi = new Instrument();
        coi.setId(UUID.randomUUID());
        coi.setSymbol("PL_BOND");
        coi.setName("Obligacje COI");
        coi.setType(InstrumentType.BOND);
        coi.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(coi.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("20"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("2000"));
        buy.setExchangeRateToBase(BigDecimal.ONE);
        buy.setExecutedAt(LocalDateTime.of(2025, 1, 10, 10, 0));
        buy.setSeriesName("COI0129");
        buy.setBondRate(new BigDecimal("10.00"));
        buy.setBondMargin(new BigDecimal("1.50"));
        buy.setTermMonths(48);

        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(
                2025, Map.of(11, new BigDecimal("3.00"), 12, new BigDecimal("3.00")));
        LocalDateTime now = LocalDateTime.of(2026, 4, 15, 14, 0);

        PortfolioValuationResponse val = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build());

        PortfolioTimelineResponse timeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build(), Timeframe.MAX);

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(coi.getId(), coi))
                        .inflation(new pl.investassist.marketdata.model.InflationSnapshot(new BigDecimal("3.00"), monthlyCpi))
                        .now(now)
                        .build(), 2026);

        assertThat(timeline.points().getLast().netProfit()).isEqualByComparingTo(val.summary().netProfit());
        assertThat(timeline.points().getLast().value()).isEqualByComparingTo(val.summary().totalValue());
        assertThat(report.months().get(3).profitNet()).isEqualByComparingTo(val.summary().netProfit());

        Transaction partialSell = new Transaction();
        partialSell.setId(UUID.randomUUID());
        partialSell.setPortfolio(p);
        partialSell.setInstrumentId(coi.getId());
        partialSell.setTransactionType(TransactionType.SELL);
        partialSell.setQuantity(new BigDecimal("10"));
        partialSell.setPrice(new BigDecimal("100"));
        partialSell.setCommission(BigDecimal.ZERO);
        partialSell.setCurrency(Currency.PLN);
        partialSell.setExchangeRate(BigDecimal.ONE);
        partialSell.setBaseAmount(new BigDecimal("1000"));
        partialSell.setExchangeRateToBase(BigDecimal.ONE);
        partialSell.setExecutedAt(LocalDateTime.of(2026, 3, 1, 10, 0));
        partialSell.setSeriesName("COI0129");

        PortfolioValuationResponse partialVal = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build());
        PortfolioTimelineResponse partialTimeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build(), Timeframe.MAX);
        AnnualReportResponse partialReport = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .inflation(new pl.investassist.marketdata.model.InflationSnapshot(new BigDecimal("3.00"), monthlyCpi))
                        .now(now)
                        .build(), 2026);

        assertThat(partialTimeline.points().getLast().netProfit()).isEqualByComparingTo(partialVal.summary().netProfit());
        assertThat(partialTimeline.points().getLast().value()).isEqualByComparingTo(partialVal.summary().totalValue());
        assertThat(partialReport.months().get(3).profitNet()).isEqualByComparingTo(partialVal.summary().netProfit());
        assertThat(partialReport.months().get(3).portfolioValue()).isEqualByComparingTo(partialVal.summary().totalValue());

        Transaction fullSell = new Transaction();
        fullSell.setId(UUID.randomUUID());
        fullSell.setPortfolio(p);
        fullSell.setInstrumentId(coi.getId());
        fullSell.setTransactionType(TransactionType.SELL);
        fullSell.setQuantity(new BigDecimal("20"));
        fullSell.setPrice(new BigDecimal("100"));
        fullSell.setCommission(BigDecimal.ZERO);
        fullSell.setCurrency(Currency.PLN);
        fullSell.setExchangeRate(BigDecimal.ONE);
        fullSell.setBaseAmount(new BigDecimal("2000"));
        fullSell.setExchangeRateToBase(BigDecimal.ONE);
        fullSell.setExecutedAt(LocalDateTime.of(2026, 3, 1, 10, 0));
        fullSell.setSeriesName("COI0129");

        PortfolioValuationResponse fullVal = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy, fullSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build());
        PortfolioTimelineResponse fullTimeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy, fullSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(now)
                        .build(), Timeframe.MAX);
        AnnualReportResponse fullReport = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy, fullSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .inflation(new pl.investassist.marketdata.model.InflationSnapshot(new BigDecimal("3.00"), monthlyCpi))
                        .now(now)
                        .build(), 2026);

        assertThat(fullVal.summary().taxPaid()).isEqualByComparingTo("38.00");
        assertThat(fullVal.summary().netProfit()).isEqualByComparingTo("162.00");
        assertThat(fullTimeline.points().getLast().netProfit()).isEqualByComparingTo("162.00");
        assertThat(fullTimeline.points().getLast().value()).isEqualByComparingTo("0.00");
        assertThat(fullReport.months().get(3).profitNet()).isEqualByComparingTo("162.00");
        assertThat(fullReport.months().get(3).portfolioValue()).isEqualByComparingTo("0.00");
    }

    @Test
    void annualReport_usesCurrentYearCpiFallbackForRealProfitPctWhenLatestMonthCpiMissing() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument etf = new Instrument();
        etf.setId(UUID.randomUUID());
        etf.setSymbol("SXR8.DE");
        etf.setName("S&P 500");
        etf.setType(InstrumentType.ETF);
        etf.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(etf.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("10"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("1000"));
        buy.setExecutedAt(LocalDateTime.of(2026, 2, 10, 9, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("SXR8.DE", 120.0, 118.0, "PLN")
                .withHistory("SXR8.DE", "PLN", Map.of(
                        LocalDate.of(2026, 2, 28), new BigDecimal("105"),
                        LocalDate.of(2026, 3, 31), new BigDecimal("112")))
                .withCurrentCpi(new BigDecimal("3.6"))
                .withMonthlyCpi(2026, 2, 3.8)
                .withMonthlyCpi(2026, 3, 3.6);

        AnnualReportResponse report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(etf.getId(), etf))
                        .quotes(market.getBatchQuotes(List.of("SXR8.DE")))
                        .histories(market.getBatchHistory(List.of("SXR8.DE"), LocalDate.of(2026, 1, 1)))
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        assertThat(report.months().get(3).realProfitPct()).isNotNull().isPositive();
    }

    @Test
    void realProfitEqualsNetProfitAtZeroInflationAfterSaleAndDividend() {
        Portfolio p = plnPortfolio();
        Instrument stock = plnStock("AAA.WA");
        List<Transaction> txs = List.of(
                plnTx(stock, TransactionType.BUY, "10", "100", LocalDate.of(2025, 1, 10)),
                plnTx(stock, TransactionType.SELL, "5", "200", LocalDate.of(2025, 6, 10)),
                plnTx(stock, TransactionType.DIVIDEND, "5", "10", LocalDate.of(2025, 7, 10)));
        Map<Integer, BigDecimal> months = new java.util.HashMap<>();
        for (int m = 1; m <= 12; m++) {
            months.put(m, BigDecimal.ZERO);
        }

        var summary = ValuationEngine.evaluate(
                ValuationFixtures.input(p, txs)
                        .instruments(Map.of(stock.getId(), stock))
                        .quotes(new FakeMarketDataPort().withQuote("AAA.WA", 100.0, 100.0, "PLN").getBatchQuotes(List.of("AAA.WA")))
                        .cpi(BigDecimal.ZERO)
                        .monthlyCpi(Map.of(2025, months, 2026, months))
                        .now(NOW)
                        .build()).summary();

        assertThat(summary.realProfitAmount()).isEqualByComparingTo(summary.netProfit());
    }

    @Test
    void projectionSeedAveragesBondRatesByValueInsteadOfTakingTheHighest() {
        Instrument tos = plnStock("TOS");
        tos.setType(InstrumentType.BOND);
        LocalDate today = LocalDate.of(2026, 6, 10);
        Transaction low = plnTx(tos, TransactionType.BUY, "10", "100", today);
        low.setBondRate(new BigDecimal("5.00"));
        low.setSeriesName("TOS0629");
        Transaction high = plnTx(tos, TransactionType.BUY, "10", "100", today);
        high.setBondRate(new BigDecimal("7.00"));
        high.setSeriesName("TOS0629");

        var seed = ValuationEngine.evaluateWithSeed(
                ValuationFixtures.input(plnPortfolio(), List.of(low, high))
                        .instruments(Map.of(tos.getId(), tos))
                        .cpi(BigDecimal.ZERO)
                        .now(today.atTime(18, 0))
                        .build()).seed();

        assertThat(seed.fixedBondYieldPct()).isEqualByComparingTo("6.00");
        assertThat(seed.indexedBondYieldPct()).isNull();
    }

    private static Portfolio plnPortfolio() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);
        return p;
    }

    private static Instrument plnStock(String symbol) {
        Instrument i = new Instrument();
        i.setId(UUID.randomUUID());
        i.setSymbol(symbol);
        i.setName(symbol);
        i.setType(InstrumentType.STOCK);
        i.setCurrency(Currency.PLN);
        return i;
    }

    private static Transaction plnTx(
            Instrument instrument, TransactionType type, String quantity, String price, LocalDate date) {
        Transaction tx = new Transaction();
        tx.setId(UUID.randomUUID());
        tx.setInstrumentId(instrument.getId());
        tx.setTransactionType(type);
        tx.setQuantity(new BigDecimal(quantity));
        tx.setPrice(new BigDecimal(price));
        tx.setCommission(BigDecimal.ZERO);
        tx.setCurrency(Currency.PLN);
        tx.setExchangeRate(BigDecimal.ONE);
        tx.setExchangeRateToBase(BigDecimal.ONE);
        tx.setBaseAmount(new BigDecimal(quantity).multiply(new BigDecimal(price)));
        tx.setExecutedAt(date.atTime(12, 0));
        return tx;
    }

    @Test
    void realProfitPercentIsNullWhenNetWithdrawnPortfolioHasNonPositiveHurdle() {
        Map<Integer, Map<Integer, BigDecimal>> cpi = Map.of(
                2025, Map.of(1, new BigDecimal("4.0"), 2, new BigDecimal("4.0"), 3, new BigDecimal("4.0")));
        List<CashFlow> flows = List.of(
                new CashFlow(-10000.0, LocalDateTime.of(2025, 1, 1, 0, 0)),
                new CashFlow(12000.0, LocalDateTime.of(2025, 2, 1, 0, 0)));

        InflationHurdle.RealReturn metrics = InflationHurdle.realReturn(
                InflationHurdle.compute(flows, List.of(), cpi, 4.0, LocalDateTime.of(2025, 3, 1, 0, 0)),
                8000.0, 4.0, null);

        assertThat(metrics).isNotNull();
        assertThat(metrics.realProfitAmount()).isGreaterThan(0.0);
        assertThat(metrics.realProfitPercent()).isNull();
    }
    @Test
    void timelineSamplingIsDailyForRecentMonthsAndPointValuesDoNotDependOnTimeframe() {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setBaseCurrency(Currency.PLN);

        Instrument coi = new Instrument();
        coi.setId(UUID.randomUUID());
        coi.setSymbol("PL_BOND");
        coi.setName("Obligacje COI");
        coi.setType(InstrumentType.BOND);
        coi.setCurrency(Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(p);
        buy.setInstrumentId(coi.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("20"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("2000"));
        buy.setExchangeRateToBase(BigDecimal.ONE);
        buy.setExecutedAt(LocalDateTime.of(2025, 1, 10, 10, 0));
        buy.setSeriesName("COI0129");
        buy.setBondRate(new BigDecimal("10.00"));
        buy.setBondMargin(new BigDecimal("1.50"));
        buy.setTermMonths(48);

        var input = ValuationFixtures.input(p, List.of(buy))
                .instruments(Map.of(coi.getId(), coi))
                .cpi(new BigDecimal("3.00"))
                .now(NOW)
                .build();

        var max = TimelineEngine.build(input, Timeframe.MAX).points();
        var oneYear = TimelineEngine.build(input, Timeframe.ONE_YEAR).points();

        LocalDate today = NOW.toLocalDate();
        assertThat(max.getFirst().date()).isEqualTo(LocalDate.of(2025, 1, 10));
        assertThat(max.getLast().date()).isEqualTo(today);
        assertThat(max).extracting(pt -> pt.date()).isSorted().doesNotHaveDuplicates();

        LocalDate denseFrom = today.minusMonths(3);
        long recentDates = max.stream().filter(pt -> pt.date().isAfter(denseFrom)).count();
        assertThat(recentDates).isEqualTo(java.time.temporal.ChronoUnit.DAYS.between(denseFrom, today));
        assertThat(max.size()).isLessThanOrEqualTo(3 + 92 + 300);

        var maxByDate = max.stream().collect(java.util.stream.Collectors.toMap(pt -> pt.date(), pt -> pt));
        var common = oneYear.stream().filter(pt -> maxByDate.containsKey(pt.date())).toList();
        assertThat(common).hasSizeGreaterThan(90);
        for (var pt : common) {
            var other = maxByDate.get(pt.date());
            assertThat(pt.value()).isEqualByComparingTo(other.value());
            assertThat(pt.invested()).isEqualByComparingTo(other.invested());
            assertThat(pt.netProfit()).isEqualByComparingTo(other.netProfit());
        }
    }
}
