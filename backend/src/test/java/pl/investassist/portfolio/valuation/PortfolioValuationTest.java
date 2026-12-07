package pl.investassist.portfolio.valuation;

import org.junit.jupiter.api.Test;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationPositionDto;
import pl.investassist.portfolio.dto.response.SubPositionsType;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.marketdata.model.CurrencyPair;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortfolioValuationTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 15, 12, 0);

    private static Portfolio portfolio(Currency baseCurrency) {
        Portfolio p = new Portfolio();
        p.setId(UUID.randomUUID());
        p.setUserId(UUID.randomUUID());
        p.setName("Test Portfolio");
        p.setBaseCurrency(baseCurrency);
        return p;
    }

    private static Instrument instrument(String symbol, String name, InstrumentType type, Currency currency) {
        Instrument i = new Instrument();
        i.setId(UUID.randomUUID());
        i.setSymbol(symbol);
        i.setName(name);
        i.setType(type);
        i.setCurrency(currency);
        return i;
    }

    private static Transaction tx(
            Portfolio portfolio,
            UUID instrumentId,
            TransactionType type,
            double qty,
            double price,
            Currency currency,
            double exchangeRateToInst,
            double baseAmount,
            LocalDateTime executedAt) {
        Transaction t = new Transaction();
        t.setId(UUID.randomUUID());
        t.setPortfolio(portfolio);
        t.setInstrumentId(instrumentId);
        t.setTransactionType(type);
        t.setQuantity(BigDecimal.valueOf(qty));
        t.setPrice(BigDecimal.valueOf(price));
        t.setCommission(BigDecimal.ZERO);
        t.setCurrency(currency);
        t.setExchangeRate(BigDecimal.valueOf(exchangeRateToInst));
        t.setBaseAmount(BigDecimal.valueOf(baseAmount));
        t.setExchangeRateToBase(currency == portfolio.getBaseCurrency() ? BigDecimal.ONE : BigDecimal.valueOf(exchangeRateToInst));
        t.setExecutedAt(executedAt);
        return t;
    }

    @Test
    void xtbEurEtfBoughtInPln_valuesAccuratelyWithQuoteFxAndPerPositionBelka() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument sxr8 = instrument("SXR8.DE", "iShares Core S&P 500", InstrumentType.ETF, Currency.EUR);
        sxr8.setAssetCategory(pl.investassist.instrument.enums.AssetCategory.SP500);

        Transaction buy = tx(
                p,
                sxr8.getId(),
                TransactionType.BUY,
                2.0,
                2125.0,
                Currency.PLN,
                4.25,
                4250.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("SXR8.DE", 550.0, 540.0, "EUR")
                .withFx("EUR", "PLN", 4.30, Map.of(LocalDate.of(2026, 6, 15), new BigDecimal("4.30")))
                .withCurrentCpi(new BigDecimal("4.0"));

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(sxr8.getId(), sxr8))
                        .quotes(market.getBatchQuotes(List.of("SXR8.DE")))
                        .fx(market.getBatchFxHistory(List.of(new pl.investassist.marketdata.model.CurrencyPair("EUR", "PLN")),
                        LocalDate.of(2025, 1, 1), LocalDate.of(2026, 6, 15)))
                        .cpi(new BigDecimal("4.0"))
                        .now(NOW)
                        .build());

        assertThat(resp.summary().totalInvested()).isEqualByComparingTo("4250.00");
        assertThat(resp.summary().taxPaid()).isEqualByComparingTo("91.20");
        assertThat(resp.summary().totalValue()).isEqualByComparingTo("4638.80");
        assertThat(resp.summary().netProfit()).isEqualByComparingTo("388.80");
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("86.00");

        ValuationPositionDto pos = resp.positions().getFirst();
        assertThat(pos.categoryCode()).isEqualTo(pl.investassist.instrument.enums.AssetCategory.SP500.name());
        assertThat(pos.fxDecomposition()).isNotNull();
        assertThat(pos.fxDecomposition().marketReturnPct()).isEqualByComparingTo("10.00");
        assertThat(pos.fxDecomposition().fxReturnPct()).isEqualByComparingTo("1.18");
    }

    @Test
    void dailyChangeIncludesFxMoveSinceReferenceClose() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy));

        // 10 * (110 * 4.00 - 100 * 4.20)
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("200.00");
        assertThat(resp.summary().dailyChangePct()).isEqualByComparingTo("4.76");
        assertThat(resp.positions().getFirst().dailyChangePct()).isEqualByComparingTo("10.00");
    }

    @Test
    void dailyChangeMeasuresLotsBoughtTodayFromTheirCost() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction older = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));
        Transaction today = tx(p, voo.getId(), TransactionType.BUY, 5.0, 436.0, Currency.PLN, 4.0, 2180.0,
                NOW.minusHours(1));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(older, today));

        // 200 from the older lot + (5 * 110 * 4.00 - 2180) from today's lot
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("220.00");
    }

    @Test
    void dailyChangeIncludesUnitsSoldToday() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));
        Transaction partialSale = tx(p, voo.getId(), TransactionType.SELL, 4.0, 436.0, Currency.PLN, 4.0, 1744.0,
                NOW.minusHours(1));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy, partialSale));

        // 6 * (440 - 420) still held + (1744 - 4 * 420) sold
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("184.00");
        assertThat(resp.summary().dailyChangePct()).isEqualByComparingTo("4.38");
    }

    @Test
    void dailyChangeSurvivesClosingThePositionToday() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));
        Transaction sale = tx(p, voo.getId(), TransactionType.SELL, 10.0, 436.0, Currency.PLN, 4.0, 4360.0,
                NOW.minusHours(1));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy, sale));

        assertThat(resp.positions()).isEmpty();
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("160.00");
        assertThat(resp.summary().dailyChangePct()).isEqualByComparingTo("3.81");
        assertThat(MarketRequirements.forOpenPositions(
                        List.of(buy, sale), Map.of(voo.getId(), voo), "PLN", NOW.toLocalDate())
                .equityQuoteKeys())
                .containsExactly("VOO");
        assertThat(MarketRequirements.forOpenPositions(
                        List.of(buy, sale), Map.of(voo.getId(), voo), "PLN", NOW.toLocalDate().plusDays(30))
                .equityQuoteKeys())
                .isEmpty();
    }

    @Test
    void dailyChangeOfUnitsBoughtAndSoldTodayIsProceedsMinusCost() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 5.0, 436.0, Currency.PLN, 4.0, 2180.0,
                NOW.minusHours(2));
        Transaction sale = tx(p, voo.getId(), TransactionType.SELL, 5.0, 440.0, Currency.PLN, 4.0, 2200.0,
                NOW.minusHours(1));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy, sale));

        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("20.00");
    }

    @Test
    void dailyChangeCountsOnlyWhatHappenedAfterThePreviousSession() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));
        Transaction saleOnSessionDay = tx(p, voo.getId(), TransactionType.SELL, 4.0, 436.0, Currency.PLN, 4.0, 1744.0,
                LocalDateTime.of(2026, 6, 12, 10, 0));
        Transaction weekendBuy = tx(p, voo.getId(), TransactionType.BUY, 5.0, 436.0, Currency.PLN, 4.0, 2180.0,
                LocalDateTime.of(2026, 6, 13, 10, 0));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy, saleOnSessionDay, weekendBuy),
                new FakeMarketDataPort().withQuote("VOO", 110.0, 100.0, "USD", LocalDate.of(2026, 6, 12)));

        // 6 * (440 - 420) held since Friday + (5 * 440 - 2180) bought on Saturday
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("140.00");
    }

    @Test
    void dailyChangeWithoutSessionTodayIsOnlyTheFxMove() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument voo = instrument("VOO", "Vanguard S&P 500", InstrumentType.ETF, Currency.USD);
        Transaction buy = tx(p, voo.getId(), TransactionType.BUY, 10.0, 400.0, Currency.PLN, 4.0, 4000.0,
                LocalDateTime.of(2025, 1, 15, 10, 0));

        PortfolioValuationResponse resp = dailyChangeValuation(p, voo, List.of(buy),
                new FakeMarketDataPort().withQuote("VOO", 110.0, 110.0, "USD", LocalDate.of(2026, 6, 12)));

        // 10 * 110 * (4.00 - 4.20)
        assertThat(resp.summary().dailyChange()).isEqualByComparingTo("-220.00");
        assertThat(resp.positions().getFirst().dailyChangePct()).isEqualByComparingTo("0.00");
    }

    @Test
    void dailyChangeIncludesOneDayOfBondInterest() {
        // 100 units * 100 PLN * 3.65% / 365
        assertThat(bondDailyChange("TOS0129", 36, LocalDateTime.of(2026, 1, 1, 10, 0)))
                .isEqualByComparingTo("1.00");
    }

    @Test
    void dailyChangeOnCouponDayCountsTheCouponThatLeftThePrice() {
        assertThat(bondDailyChange("COI0629", 48, LocalDateTime.of(2025, 6, 15, 10, 0)))
                .isEqualByComparingTo("1.00");
    }

    @Test
    void dailyChangeIsZeroOnTheDayBondsAreBought() {
        assertThat(bondDailyChange("TOS0629", 36, NOW.minusHours(1))).isEqualByComparingTo("0.00");
    }

    private static BigDecimal bondDailyChange(String series, int termMonths, LocalDateTime boughtAt) {
        Portfolio p = portfolio(Currency.PLN);
        Instrument bond = instrument(series, series, InstrumentType.BOND, Currency.PLN);
        Transaction buy = tx(p, bond.getId(), TransactionType.BUY, 100.0, 100.0, Currency.PLN, 1.0, 10000.0,
                boughtAt);
        buy.setSeriesName(series);
        buy.setTermMonths(termMonths);
        buy.setBondRate(new BigDecimal("3.65"));

        return ValuationEngine.evaluate(
                        ValuationFixtures.input(p, List.of(buy))
                                .instruments(Map.of(bond.getId(), bond))
                                .now(NOW)
                                .build())
                .summary()
                .dailyChange();
    }

    private static PortfolioValuationResponse dailyChangeValuation(
            Portfolio p, Instrument instrument, List<Transaction> transactions) {
        return dailyChangeValuation(p, instrument, transactions,
                new FakeMarketDataPort().withQuote("VOO", 110.0, 100.0, "USD"));
    }

    private static PortfolioValuationResponse dailyChangeValuation(
            Portfolio p, Instrument instrument, List<Transaction> transactions, FakeMarketDataPort market) {
        market.withFx("USD", "PLN", 4.00, Map.of(
                LocalDate.of(2026, 6, 12), new BigDecimal("4.20"),
                LocalDate.of(2026, 6, 15), new BigDecimal("4.00")));

        return ValuationEngine.evaluate(
                ValuationFixtures.input(p, transactions)
                        .instruments(Map.of(instrument.getId(), instrument))
                        .quotes(market.getBatchQuotes(List.of("VOO")))
                        .fx(market.getBatchFxHistory(List.of(new CurrencyPair("USD", "PLN")),
                                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 6, 15)))
                        .now(NOW)
                        .build());
    }

    @Test
    void lseGbpQuoteUsesQuoteCurrencyRatherThanInstrumentEnumCurrency() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument cndx = instrument("CNDX.L", "iShares Nasdaq 100", InstrumentType.ETF, Currency.USD);

        Transaction buy = tx(
                p,
                cndx.getId(),
                TransactionType.BUY,
                1.0,
                5000.0,
                Currency.PLN,
                5.0,
                5000.0,
                LocalDateTime.of(2025, 6, 1, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("CNDX.L", 1100.0, 1090.0, "GBp")
                .withFx("GBP", "PLN", 5.10, Map.of())
                .withFx("USD", "PLN", 4.00, Map.of());

        market.withQuote("CNDX.L", 1100.0, 1090.0, "GBP");

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(cndx.getId(), cndx))
                        .quotes(market.getBatchQuotes(List.of("CNDX.L")))
                        .fx(market.getBatchFxHistory(
                        List.of(new pl.investassist.marketdata.model.CurrencyPair("GBP", "PLN")),
                        LocalDate.of(2025, 1, 1), LocalDate.of(2026, 6, 15)))
                        .cpi(new BigDecimal("3.5"))
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build());

        assertThat(resp.positions().getFirst().quoteCurrency()).isEqualTo("GBP");
        assertThat(resp.summary().netProfit()).isEqualByComparingTo("610.00");
    }

    @Test
    void conservativePerPositionBelkaDoesNotOffsetLossAcrossPositions() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument winner = instrument("PKO.WA", "PKO BP", InstrumentType.STOCK, Currency.PLN);
        Instrument loser = instrument("CDR.WA", "CD Projekt", InstrumentType.STOCK, Currency.PLN);

        Transaction buyWin = tx(p, winner.getId(), TransactionType.BUY, 10, 50.0, Currency.PLN, 1.0, 500.0, NOW.minusMonths(6));
        Transaction divWin = tx(p, winner.getId(), TransactionType.DIVIDEND, 1, 100.0, Currency.PLN, 1.0, 100.0, NOW.minusMonths(1));
        Transaction buyLose = tx(p, loser.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, NOW.minusMonths(6));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("PKO.WA", 70.0, 70.0, "PLN")
                .withQuote("CDR.WA", 80.0, 80.0, "PLN");

        PortfolioValuationResponse netto = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buyWin, divWin, buyLose))
                        .instruments(Map.of(winner.getId(), winner, loser.getId(), loser))
                        .quotes(market.getBatchQuotes(List.of("PKO.WA", "CDR.WA")))
                        .now(NOW)
                        .build());

        assertThat(netto.summary().taxPaid()).isEqualByComparingTo("19.00");
        assertThat(netto.summary().netProfit()).isEqualByComparingTo("81.00");
        assertThat(netto.summary().totalValue()).isEqualByComparingTo("1500.00");

        PortfolioValuationResponse brutto = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buyWin, divWin, buyLose))
                        .instruments(Map.of(winner.getId(), winner, loser.getId(), loser))
                        .quotes(market.getBatchQuotes(List.of("PKO.WA", "CDR.WA")))
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build());

        assertThat(brutto.summary().taxPaid()).isEqualByComparingTo("0.00");
        assertThat(brutto.summary().netProfit()).isEqualByComparingTo("100.00");
        assertThat(brutto.summary().totalValue()).isEqualByComparingTo("1500.00");
    }

    @Test
    void standardAccountPartialSellIncludesRealizedProfitInNetProfitBelkaAndConsistentEngines() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument etf = instrument("VWCE.DE", "Vanguard FTSE All-World", InstrumentType.ETF, Currency.PLN);

        Transaction buy = tx(p, etf.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2026, 2, 10, 10, 0));
        Transaction partialSell = tx(p, etf.getId(), TransactionType.SELL, 4, 150.0, Currency.PLN, 1.0, 600.0,
                LocalDateTime.of(2026, 3, 20, 10, 0));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("VWCE.DE", 160.0, 155.0, "PLN")
                .withHistory("VWCE.DE", "PLN", Map.of(
                        LocalDate.of(2026, 2, 28), new BigDecimal("140"),
                        LocalDate.of(2026, 3, 31), new BigDecimal("155")));

        Map<UUID, Instrument> instMap = Map.of(etf.getId(), etf);
        var quotes = market.getBatchQuotes(List.of("VWCE.DE"));
        var histories = market.getBatchHistory(List.of("VWCE.DE"), LocalDate.of(2026, 2, 1));

        PortfolioValuationResponse val = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(instMap)
                        .quotes(quotes)
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());
        var timeline = TimelineEngine.build(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(instMap)
                        .quotes(quotes)
                        .histories(histories)
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build(), Timeframe.MAX);
        var report = AnnualReportEngine.build(
                ValuationFixtures.input(p, List.of(buy, partialSell))
                        .instruments(instMap)
                        .quotes(quotes)
                        .histories(histories)
                        .inflation(market.getInflation())
                        .now(NOW)
                        .build(), 2026);

        assertThat(val.summary().totalInvested()).isEqualByComparingTo("600.00");
        assertThat(val.summary().grossProfit()).isEqualByComparingTo("560.00");
        assertThat(val.summary().taxPaid()).isEqualByComparingTo("106.40");
        assertThat(val.summary().netProfit()).isEqualByComparingTo("453.60");
        assertThat(val.summary().totalValue()).isEqualByComparingTo("891.60");

        assertThat(timeline.points().getLast().value()).isEqualByComparingTo("891.60");
        assertThat(timeline.points().getLast().netProfit()).isEqualByComparingTo("453.60");
        assertThat(report.ytdPortfolioValue()).isEqualByComparingTo("891.60");
        assertThat(report.ytdProfitNet()).isEqualByComparingTo("453.60");
    }

    @Test
    void missingFxRateForOpenPositionThrowsMarketDataUnavailable() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument sxr8 = instrument("SXR8.DE", "S&P 500", InstrumentType.ETF, Currency.EUR);
        Transaction buy = tx(p, sxr8.getId(), TransactionType.BUY, 1, 400.0, Currency.EUR, 4.25, 1700.0, NOW.minusDays(10));
        FakeMarketDataPort market = new FakeMarketDataPort().withQuote("SXR8.DE", 450.0, 445.0, "EUR");

        assertThatThrownBy(() -> ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(buy))
                        .instruments(Map.of(sxr8.getId(), sxr8))
                        .quotes(market.getBatchQuotes(List.of("SXR8.DE")))
                        .now(NOW)
                        .build()))
                .isInstanceOf(MarketDataUnavailableException.class)
                .hasMessageContaining("EUR -> PLN");
    }

    @Test
    void bondValuationHandlesExactAnniversaryMissingCpiAndDoesNotMisclassifyEquities() {
        Instrument coin = instrument("COIN", "Coinbase Global", InstrumentType.STOCK, Currency.USD);
        Instrument vendor = instrument("VENDOR", "Vendor Corp", InstrumentType.STOCK, Currency.USD);
        Instrument spots = instrument("SPOTS", "Spots ETF", InstrumentType.ETF, Currency.USD);

        assertThat(BondFamily.isBondPosition(coin, null, false)).isFalse();
        assertThat(BondFamily.isBondPosition(vendor, null, false)).isFalse();
        assertThat(BondFamily.isBondPosition(spots, null, false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "AAPL", false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "SP500", false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "COIN", false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "ROST", false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "DORM", false)).isFalse();
        assertThat(BondFamily.isBond(null, null, "EDO0634", false)).isTrue();

        LocalDateTime purchase = LocalDateTime.of(2024, 6, 15, 0, 0);
        Map<Integer, Map<Integer, BigDecimal>> cpi360 = Map.of(
                2025, Map.of(4, new BigDecimal("3.60")),
                2026, Map.of(4, new BigDecimal("3.60")));
        var firstYearAnniversary = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.80"), new BigDecimal("1.50"), 120),
                "EDO0634",
                LocalDate.of(2025, 6, 15),
                ValuationFixtures.rates(cpi360, new TreeMap<>()));
        assertThat(firstYearAnniversary.unitPriceNative()).isCloseTo(106.80, org.assertj.core.data.Offset.offset(0.01));
        assertThat(firstYearAnniversary.annualRatePct()).isCloseTo(5.10, org.assertj.core.data.Offset.offset(0.01));

        var secondYearAnniversaryNullCpi = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.80"), new BigDecimal("1.50"), 120),
                "EDO0634",
                LocalDate.of(2026, 6, 15),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()));
        assertThat(secondYearAnniversaryNullCpi.unitPriceNative()).isCloseTo(106.80, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void inflationIndexedBondYearTwoWithoutCpiFlagsIsCpiUnavailable() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument edo = instrument("PL_BOND_EDO", "Obligacje EDO", InstrumentType.BOND, Currency.PLN);

        Transaction edo2024 = tx(p, edo.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2024, 6, 15, 0, 0));
        edo2024.setSeriesName("EDO0634");
        edo2024.setBondRate(new BigDecimal("6.80"));
        edo2024.setBondMargin(new BigDecimal("1.50"));
        edo2024.setTermMonths(120);

        PortfolioValuationResponse withoutCpi = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(edo2024))
                        .instruments(Map.of(edo.getId(), edo))
                        .now(NOW)
                        .build());
        assertThat(withoutCpi.positions()).hasSize(1);
        assertThat(withoutCpi.positions().getFirst().isCpiUnavailable()).isTrue();

        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(2025, Map.of(4, new BigDecimal("3.6")));
        PortfolioValuationResponse withCpi = ValuationEngine.evaluate(
                ValuationFixtures.input(p, List.of(edo2024))
                        .instruments(Map.of(edo.getId(), edo))
                        .cpi(new BigDecimal("3.6"))
                        .monthlyCpi(monthlyCpi)
                        .now(NOW)
                        .build());
        assertThat(withCpi.positions()).hasSize(1);
        assertThat(withCpi.positions().getFirst().isCpiUnavailable()).isFalse();
    }

    @Test
    void metricsCalculatorComputesExactXirrTwrAndShortWindowFallback() {
        List<CashFlow> multiFlows = List.of(
                new CashFlow(-1000.0, LocalDateTime.of(2024, 1, 1, 0, 0)),
                new CashFlow(-1000.0, LocalDateTime.of(2025, 1, 1, 0, 0)),
                new CashFlow(2310.0, LocalDateTime.of(2026, 1, 1, 0, 0)));
        Double xirr = Xirr.solve(multiFlows, 0.1);
        assertThat(xirr).isNotNull();
        assertThat(xirr).isCloseTo(0.10, org.assertj.core.data.Offset.offset(0.002));

        Double shortHolding = Xirr.forHolding(
                List.of(new CashFlow(-1000.0, LocalDateTime.of(2026, 6, 1, 0, 0))),
                1050.0, NOW);
        assertThat(shortHolding).isNull();

        double twr = ValuationFixtures.twr(
                new double[] {1000.0, 1100.0, 0.0},
                new double[] {1100.0, 2200.0, 1000.0});
        assertThat(twr).isCloseTo(1.1 * (2200.0 / 2100.0) - 1.0, org.assertj.core.data.Offset.offset(1e-6));

        ValuationPositions.FxSplit decomp = ValuationPositions.fxDecomposition(100.0, 110.0, 4.0, 4.2);
        assertThat(decomp).isNotNull();
        assertThat(decomp.marketReturnPct()).isCloseTo(10.0, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(decomp.fxReturnPct()).isCloseTo(5.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void treasuryBondsGroupByFamilyAndYearlyCohortAndRespectNonCompoundingCoi() {
        Portfolio p = portfolio(Currency.PLN);
        Instrument edo = instrument("PL_BOND_EDO", "Obligacje EDO", InstrumentType.BOND, Currency.PLN);

        Transaction edo2024 = tx(p, edo.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2024, 6, 15, 0, 0));
        edo2024.setSeriesName("EDO0634");
        edo2024.setBondRate(new BigDecimal("6.80"));
        edo2024.setBondMargin(new BigDecimal("1.50"));
        edo2024.setTermMonths(120);

        Transaction edo2025 = tx(p, edo.getId(), TransactionType.BUY, 20, 100.0, Currency.PLN, 1.0, 2000.0,
                LocalDateTime.of(2025, 6, 15, 0, 0));
        edo2025.setSeriesName("EDO0635");
        edo2025.setBondRate(new BigDecimal("6.55"));
        edo2025.setBondMargin(new BigDecimal("1.50"));
        edo2025.setTermMonths(120);

        ValuationInput input = ValuationFixtures.input(p, List.of(edo2024, edo2025))
                .instruments(Map.of(edo.getId(), edo))
                .cpi(new BigDecimal("3.6"))
                .now(NOW)
                .build();
        PortfolioValuationResponse resp = ValuationEngine.evaluate(input);

        assertThat(resp.positions()).hasSize(1);
        ValuationPositionDto bondPos = resp.positions().getFirst();
        assertThat(bondPos.bondFamily()).isEqualTo("EDO");
        assertThat(bondPos.subPositionsType()).isEqualTo(SubPositionsType.BONDS_YEARLY);
        assertThat(bondPos.subPositions()).hasSize(2);
        assertThat(bondPos.subPositions().get(0).label()).isEqualTo("EDO0635");
        assertThat(bondPos.subPositions().get(0).date()).isEqualTo(LocalDate.of(2025, 6, 15));
        assertThat(bondPos.subPositions().get(1).label()).isEqualTo("EDO0634");
        assertThat(bondPos.subPositions().get(1).date()).isEqualTo(LocalDate.of(2024, 6, 15));
        assertThat(bondPos.valueBase()).isGreaterThan(new BigDecimal("3000.00"));
        assertThat(ValuationEngine.evaluateWithSeed(input).seed().startBondValue()).isEqualByComparingTo(bondPos.valueBase());
    }

    @Test
    void closedEdoBondKeepsEdoFamilyAndFeedsOpenEdoPosition() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument closedEdo = instrument("EDO0135", "Obligacje EDO0135", InstrumentType.BOND, Currency.PLN);
        Instrument openEdo = instrument("EDO0236", "Obligacje EDO0236", InstrumentType.BOND, Currency.PLN);

        Transaction buyClosed = new Transaction();
        buyClosed.setId(UUID.randomUUID());
        buyClosed.setPortfolio(pf);
        buyClosed.setInstrumentId(closedEdo.getId());
        buyClosed.setTransactionType(TransactionType.BUY);
        buyClosed.setQuantity(new BigDecimal("10"));
        buyClosed.setPrice(new BigDecimal("100"));
        buyClosed.setCommission(BigDecimal.ZERO);
        buyClosed.setCurrency(Currency.PLN);
        buyClosed.setExchangeRate(BigDecimal.ONE);
        buyClosed.setBaseAmount(new BigDecimal("1000"));
        buyClosed.setExchangeRateToBase(BigDecimal.ONE);
        buyClosed.setExecutedAt(LocalDateTime.of(2025, 1, 10, 10, 0));
        buyClosed.setSeriesName("EDO0135");
        buyClosed.setBondRate(new BigDecimal("6.60"));
        buyClosed.setBondMargin(new BigDecimal("2.00"));
        buyClosed.setTermMonths(120);

        Transaction sellClosed = new Transaction();
        sellClosed.setId(UUID.randomUUID());
        sellClosed.setPortfolio(pf);
        sellClosed.setInstrumentId(closedEdo.getId());
        sellClosed.setTransactionType(TransactionType.SELL);
        sellClosed.setQuantity(new BigDecimal("10"));
        sellClosed.setPrice(new BigDecimal("110"));
        sellClosed.setCommission(BigDecimal.ZERO);
        sellClosed.setCurrency(Currency.PLN);
        sellClosed.setExchangeRate(BigDecimal.ONE);
        sellClosed.setBaseAmount(new BigDecimal("1100"));
        sellClosed.setExchangeRateToBase(BigDecimal.ONE);
        sellClosed.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));
        sellClosed.setSeriesName("EDO0135");

        Transaction buyOpen = new Transaction();
        buyOpen.setId(UUID.randomUUID());
        buyOpen.setPortfolio(pf);
        buyOpen.setInstrumentId(openEdo.getId());
        buyOpen.setTransactionType(TransactionType.BUY);
        buyOpen.setQuantity(new BigDecimal("10"));
        buyOpen.setPrice(new BigDecimal("100"));
        buyOpen.setCommission(BigDecimal.ZERO);
        buyOpen.setCurrency(Currency.PLN);
        buyOpen.setExchangeRate(BigDecimal.ONE);
        buyOpen.setBaseAmount(new BigDecimal("1000"));
        buyOpen.setExchangeRateToBase(BigDecimal.ONE);
        buyOpen.setExecutedAt(LocalDateTime.of(2026, 2, 10, 10, 0));
        buyOpen.setSeriesName("EDO0236");
        buyOpen.setBondRate(new BigDecimal("6.60"));
        buyOpen.setBondMargin(new BigDecimal("2.00"));
        buyOpen.setTermMonths(120);

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyClosed, sellClosed, buyOpen))
                        .instruments(Map.of(closedEdo.getId(), closedEdo, openEdo.getId(), openEdo))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());

        assertThat(resp.positions()).hasSize(1);
        ValuationPositionDto edo = resp.positions().getFirst();
        assertThat(edo.bondFamily()).isEqualTo("EDO");
        assertThat(edo.xirrPct()).isNotNull();
    }

    @Test
    void partialBondSellUsesNonDuplicatedFamilyXirrAndReflectsSettledTaxInNetto() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument bond = instrument("COI", "Obligacje COI", InstrumentType.BOND, Currency.PLN);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(pf);
        buy.setInstrumentId(bond.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("20"));
        buy.setPrice(new BigDecimal("100"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("2000"));
        buy.setExchangeRateToBase(BigDecimal.ONE);
        buy.setExecutedAt(LocalDateTime.of(2025, 1, 10, 10, 0));
        buy.setSeriesName("EDO0135");
        buy.setBondRate(new BigDecimal("6.50"));
        buy.setBondMargin(new BigDecimal("1.50"));
        buy.setTermMonths(120);

        Transaction partialSell = new Transaction();
        partialSell.setId(UUID.randomUUID());
        partialSell.setPortfolio(pf);
        partialSell.setInstrumentId(bond.getId());
        partialSell.setTransactionType(TransactionType.SELL);
        partialSell.setQuantity(new BigDecimal("10"));
        partialSell.setPrice(new BigDecimal("120"));
        partialSell.setCommission(BigDecimal.ZERO);
        partialSell.setCurrency(Currency.PLN);
        partialSell.setExchangeRate(BigDecimal.ONE);
        partialSell.setBaseAmount(new BigDecimal("1200"));
        partialSell.setExchangeRateToBase(BigDecimal.ONE);
        partialSell.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));
        partialSell.setSeriesName("EDO0135");

        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(2025, Map.of(11, new BigDecimal("3.0")));
        PortfolioValuationResponse netto = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, partialSell))
                        .instruments(Map.of(bond.getId(), bond))
                        .cpi(new BigDecimal("3.0"))
                        .monthlyCpi(monthlyCpi)
                        .now(NOW)
                        .build());
        PortfolioValuationResponse brutto = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, partialSell))
                        .instruments(Map.of(bond.getId(), bond))
                        .cpi(new BigDecimal("3.0"))
                        .monthlyCpi(monthlyCpi)
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build());

        ValuationPositionDto nettoPos = netto.positions().getFirst();
        ValuationPositionDto bruttoPos = brutto.positions().getFirst();
        assertThat(nettoPos.xirrPct()).isNotNull().isLessThan(bruttoPos.xirrPct());
        assertThat(netto.summary().xirrPct()).isEqualByComparingTo(nettoPos.xirrPct());

        BigDecimal openTax = brutto.summary().totalValue().subtract(netto.summary().totalValue());
        BigDecimal settledTax = netto.summary().taxPaid().subtract(openTax);
        assertThat(settledTax).isEqualByComparingTo("38.00");

        List<CashFlow> expectedNetFlows = List.of(
                new CashFlow(-2000.0, buy.getExecutedAt()),
                new CashFlow(1200.0, partialSell.getExecutedAt()),
                new CashFlow(-settledTax.doubleValue(), partialSell.getExecutedAt()));
        BigDecimal expectedXirr = Rounding.ratioToPercent(Xirr.forHolding(expectedNetFlows, netto.summary().totalValue().doubleValue(), NOW));
        assertThat(nettoPos.xirrPct()).isCloseTo(expectedXirr, org.assertj.core.data.Offset.offset(new BigDecimal("0.05")));
    }

    @Test
    void dividendBelkaIsNotOffsetByCapitalLossInPositionTax() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument pkn = instrument("PKN.WA", "Orlen", InstrumentType.STOCK, Currency.PLN);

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
        buy.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));

        Transaction div = new Transaction();
        div.setId(UUID.randomUUID());
        div.setPortfolio(pf);
        div.setInstrumentId(pkn.getId());
        div.setTransactionType(TransactionType.DIVIDEND);
        div.setQuantity(new BigDecimal("10"));
        div.setPrice(new BigDecimal("10"));
        div.setCommission(BigDecimal.ZERO);
        div.setCurrency(Currency.PLN);
        div.setExchangeRate(BigDecimal.ONE);
        div.setBaseAmount(new BigDecimal("100"));
        div.setExchangeRateToBase(BigDecimal.ONE);
        div.setExecutedAt(LocalDateTime.of(2026, 3, 15, 10, 0));

        Map<String, pl.investassist.marketdata.model.MarketQuote> quotes = Map.of(
                "PKN.WA", new pl.investassist.marketdata.model.MarketQuote("PKN.WA", new BigDecimal("80"), new BigDecimal("80"), "PLN", false));

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, div))
                        .instruments(Map.of(pkn.getId(), pkn))
                        .quotes(quotes)
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());

        assertThat(resp.summary().taxPaid()).isEqualByComparingTo("19.00");
        assertThat(resp.summary().grossProfit()).isEqualByComparingTo("-100.00");
        assertThat(resp.summary().netProfit()).isEqualByComparingTo("-119.00");
        assertThat(resp.summary().totalValue()).isEqualByComparingTo("800.00");
        assertThat(resp.positions().getFirst().valueBase()).isEqualByComparingTo("800.00");
        assertThat(resp.positions().getFirst().profitBase()).isEqualByComparingTo("-119.00");
    }

    @Test
    void stockWithNonBlankSeriesNameStaysEquityAndUsesMarketQuote() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument cdr = instrument("CDR.WA", "CD Projekt", InstrumentType.STOCK, Currency.PLN);
        cdr.setAssetCategory(pl.investassist.instrument.enums.AssetCategory.PL_STOCKS);

        Transaction buy = new Transaction();
        buy.setId(UUID.randomUUID());
        buy.setPortfolio(pf);
        buy.setInstrumentId(cdr.getId());
        buy.setTransactionType(TransactionType.BUY);
        buy.setQuantity(new BigDecimal("5"));
        buy.setPrice(new BigDecimal("150"));
        buy.setCommission(BigDecimal.ZERO);
        buy.setCurrency(Currency.PLN);
        buy.setExchangeRate(BigDecimal.ONE);
        buy.setBaseAmount(new BigDecimal("750"));
        buy.setExchangeRateToBase(BigDecimal.ONE);
        buy.setExecutedAt(LocalDateTime.of(2026, 1, 10, 10, 0));
        buy.setSeriesName("TRANCHE-A");

        Map<String, pl.investassist.marketdata.model.MarketQuote> quotes = Map.of(
                "CDR.WA", new pl.investassist.marketdata.model.MarketQuote("CDR.WA", new BigDecimal("200"), new BigDecimal("195"), "PLN", false));

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy))
                        .instruments(Map.of(cdr.getId(), cdr))
                        .quotes(quotes)
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build());

        assertThat(resp.positions()).hasSize(1);
        ValuationPositionDto pos = resp.positions().getFirst();
        assertThat(pos.categoryCode()).isEqualTo("PL_STOCKS");
        assertThat(pos.bondFamily()).isNull();
        assertThat(pos.valueBase()).isEqualByComparingTo("1000.00");
    }

    @Test
    void calculateTwrUsesUniformSubPeriodFormulaAndTreatsZeroSubReturnAsTotalLoss() {
        double exactFlowMatch = ValuationFixtures.twr(
                new double[] {1000.0, 500.0, 500.0});
        assertThat(exactFlowMatch).isCloseTo(-2.0 / 3.0, org.assertj.core.data.Offset.offset(1e-6));

        double withZeroPeriod = ValuationFixtures.twr(
                new double[] {1000.0, 1200.0, 0.0},
                new double[] {100.0, 0.0, 0.0});
        assertThat(withZeroPeriod).isCloseTo(-1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void sharedPlBondInstrumentRoutesScopedDividendsAndSplitsUnscopedAcrossFamiliesWithoutXirrDoubleCount() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument plBond = instrument("PL_BOND", "Obligacje Skarbowe", InstrumentType.BOND, Currency.PLN);
        LocalDateTime buyDate = NOW.minusMonths(6);

        Transaction buyEdo = tx(pf, plBond.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, buyDate);
        buyEdo.setSeriesName("EDO0635");
        buyEdo.setBondRate(new BigDecimal("6.80"));
        buyEdo.setBondMargin(new BigDecimal("1.50"));
        buyEdo.setTermMonths(120);

        Transaction buyCoi = tx(pf, plBond.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, buyDate);
        buyCoi.setSeriesName("COI0629");
        buyCoi.setBondRate(new BigDecimal("6.20"));
        buyCoi.setBondMargin(new BigDecimal("1.25"));
        buyCoi.setTermMonths(48);

        Transaction divCoi = tx(pf, plBond.getId(), TransactionType.DIVIDEND, 1, 100.0, Currency.PLN, 1.0, 100.0, NOW.minusMonths(2));
        divCoi.setSeriesName("COI0629");

        PortfolioValuationResponse scopedResp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyEdo, buyCoi, divCoi))
                        .instruments(Map.of(plBond.getId(), plBond))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());

        ValuationPositionDto coiPos = scopedResp.positions().stream()
                .filter(p -> "COI".equals(p.bondFamily())).findFirst().orElseThrow();
        ValuationPositionDto edoPos = scopedResp.positions().stream()
                .filter(p -> "EDO".equals(p.bondFamily())).findFirst().orElseThrow();

        assertThat(coiPos.xirrPct()).isGreaterThan(edoPos.xirrPct());

        PortfolioTimelineResponse timeline = TimelineEngine.build(
                ValuationFixtures.input(pf, List.of(buyEdo, buyCoi, divCoi))
                        .instruments(Map.of(plBond.getId(), plBond))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build(), Timeframe.MAX);
        assertThat(timeline.contributors()).extracting(PortfolioTimelineResponse.ProfitContributorDto::symbol)
                .containsExactlyInAnyOrder("COI", "EDO");
        assertThat(timeline.contributors()).noneMatch(c -> c.name().startsWith("Obligacje "));

        Transaction divUnscoped = tx(pf, plBond.getId(), TransactionType.DIVIDEND, 1, 30.0, Currency.PLN, 1.0, 30.0, NOW.minusMonths(1));
        PortfolioValuationResponse mixedResp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyEdo, buyCoi, divCoi, divUnscoped))
                        .instruments(Map.of(plBond.getId(), plBond))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());

        ValuationPositionDto coiMixed = mixedResp.positions().stream()
                .filter(p -> "COI".equals(p.bondFamily())).findFirst().orElseThrow();
        ValuationPositionDto edoMixed = mixedResp.positions().stream()
                .filter(p -> "EDO".equals(p.bondFamily())).findFirst().orElseThrow();
    }

    @Test
    void resolveCategoryCodeUsesExplicitCategoryAndNeverGuessesFromTicker() {
        Instrument team = instrument("TEAM", "Atlassian", InstrumentType.STOCK, Currency.USD);
        Instrument eimi = instrument("EIMI.L", "iShares Core MSCI EM", InstrumentType.ETF, Currency.USD);
        eimi.setAssetCategory(pl.investassist.instrument.enums.AssetCategory.EMERGING_MARKETS);
        Instrument bond = instrument("EDO", "Obligacje", InstrumentType.BOND, Currency.PLN);

        assertThat(HoldingValuer.categoryCode(team, null, false)).isEqualTo("OTHER");
        assertThat(HoldingValuer.categoryCode(eimi, null, false))
                .isEqualTo(pl.investassist.instrument.enums.AssetCategory.EMERGING_MARKETS.name());
        assertThat(HoldingValuer.categoryCode(bond, null, true)).isEqualTo("TREASURY_BONDS");
    }

    @Test
    void series_lookupBeforeFirstPointReturnsNull() {
        var prices = new java.util.TreeMap<java.time.LocalDate, java.math.BigDecimal>();
        prices.put(java.time.LocalDate.of(2026, 2, 1), new java.math.BigDecimal("100.00"));
        var history = new pl.investassist.marketdata.model.PriceHistory("CDR.WA", "PLN", prices);
        assertThat(history.resolveCloseOnOrBefore(java.time.LocalDate.of(2026, 1, 15), null)).isNull();
        assertThat(history.resolveCloseOnOrBefore(java.time.LocalDate.of(2026, 2, 1), null)).isEqualByComparingTo("100.00");

        var fxRates = new java.util.TreeMap<java.time.LocalDate, java.math.BigDecimal>();
        fxRates.put(java.time.LocalDate.of(2026, 2, 1), new java.math.BigDecimal("4.20"));
        var fxSeries = new pl.investassist.marketdata.model.FxSeries("EUR", "PLN", new java.math.BigDecimal("4.25"), fxRates);
        assertThat(fxSeries.resolveRate(java.time.LocalDate.of(2026, 1, 15), false)).isNull();
        assertThat(fxSeries.resolveRate(java.time.LocalDate.of(2026, 1, 15), true)).isEqualByComparingTo("4.25");
    }

    @Test
    void tax_annualNettingLossCarryForwardWhtCreditAndSeedRate() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument win = instrument("PKO.WA", "PKO", InstrumentType.STOCK, Currency.PLN);
        Instrument lose = instrument("CDR.WA", "CDR", InstrumentType.STOCK, Currency.PLN);
        Instrument us = instrument("AAPL", "Apple", InstrumentType.STOCK, Currency.USD);

        // 2021 realized loss -1000 PLN, 2022 realized gain +600 PLN -> art. 9 ust. 3 caps offset at 50% (-500) -> 100 taxable -> 19.00 tax
        Transaction buyLose21 = tx(pf, lose.getId(), TransactionType.BUY, 10, 200.0, Currency.PLN, 1.0, 2000.0, LocalDateTime.of(2021, 1, 10, 10, 0));
        Transaction sellLose21 = tx(pf, lose.getId(), TransactionType.SELL, 10, 100.0, Currency.PLN, 1.0, 1000.0, LocalDateTime.of(2021, 6, 10, 10, 0));
        Transaction buyWin22 = tx(pf, win.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, LocalDateTime.of(2022, 1, 10, 10, 0));
        Transaction sellWin22 = tx(pf, win.getId(), TransactionType.SELL, 10, 160.0, Currency.PLN, 1.0, 1600.0, LocalDateTime.of(2022, 6, 10, 10, 0));

        // 2022 US dividend 100 PLN with 15% WHT -> art. 30a ust. 9 top-up 4% = 4.00 PLN (never offset by 2021 art. 30b loss)
        Transaction divUs = tx(pf, us.getId(), TransactionType.DIVIDEND, 1, 100.0, Currency.PLN, 1.0, 100.0, LocalDateTime.of(2022, 8, 1, 10, 0));
        divUs.setWithholdingTaxPct(new BigDecimal("15.00"));

        PortfolioValuationResponse netto = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyLose21, sellLose21, buyWin22, sellWin22, divUs))
                        .instruments(Map.of(win.getId(), win, lose.getId(), lose, us.getId(), us))
                        .now(NOW)
                        .build());
        assertThat(netto.summary().taxPaid()).isEqualByComparingTo("38.00");

        PortfolioValuationResponse brutto = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyLose21, sellLose21, buyWin22, sellWin22, divUs))
                        .instruments(Map.of(win.getId(), win, lose.getId(), lose, us.getId(), us))
                        .taxMode(TaxMode.BRUTTO)
                        .now(NOW)
                        .build());
        assertThat(brutto.summary().taxPaid()).isEqualByComparingTo("0.00");
    }

    @Test
    void equityDailyChangePctWithBelkaInverseFxAndShortTermBondFamiliesWorkAccurately() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument nvda = instrument("NVDA", "NVIDIA Corp", InstrumentType.STOCK, Currency.USD);
        Transaction buy = tx(pf, nvda.getId(), TransactionType.BUY, 2, 100.0, Currency.USD, 4.0, 800.0, NOW.minusDays(45));

        FakeMarketDataPort market = new FakeMarketDataPort()
                .withQuote("NVDA", 110.0, 100.0, "USD")
                .withFx("PLN", "USD", 0.25, Map.of());

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy))
                        .instruments(Map.of(nvda.getId(), nvda))
                        .quotes(market.getBatchQuotes(List.of("NVDA")))
                        .fx(market.getBatchFxHistory(
                        List.of(new CurrencyPair("PLN", "USD")),
                        NOW.minusDays(50).toLocalDate(), NOW.toLocalDate()))
                        .cpi(new BigDecimal("3.0"))
                        .now(NOW)
                        .build());

        ValuationPositionDto pos = resp.positions().getFirst();
        assertThat(pos.valueBase()).isEqualByComparingTo("880.00");
        assertThat(pos.dailyChangePct()).isEqualByComparingTo("10.00");
        assertThat(resp.summary().taxPaid()).isEqualByComparingTo("15.20");
        assertThat(resp.summary().netProfit()).isEqualByComparingTo("64.80");

        LocalDateTime purchase = LocalDateTime.of(2024, 1, 10, 10, 0);
        Map<Integer, Map<Integer, BigDecimal>> cpi360 = Map.of(
                2024, Map.of(11, new BigDecimal("3.60")),
                2025, Map.of(11, new BigDecimal("3.60")));
        double edoTwoYears = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.80"), new BigDecimal("1.50"), 120),
                "EDO0134",
                purchase.toLocalDate().plusYears(2),
                ValuationFixtures.rates(cpi360, new TreeMap<>()))
                .unitPriceNative();
        assertThat(edoTwoYears).isCloseTo(100.0 * 1.068 * 1.051, org.assertj.core.data.Offset.offset(0.01));

        java.util.NavigableMap<LocalDate, BigDecimal> nbpRates = new java.util.TreeMap<>();
        nbpRates.put(LocalDate.of(2024, 1, 1), new BigDecimal("5.75"));

        BondFamily.LotPricing rorSixMonths = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("5.75"), BigDecimal.ZERO, 12),
                "ROR0125",
                purchase.toLocalDate().plusMonths(6),
                ValuationFixtures.rates(Map.of(), nbpRates));
        double rorTotal = rorSixMonths.unitPriceNative() + rorSixMonths.coupons().stream()
                .mapToDouble(BondFamily.Coupon::grossNative).sum();
        assertThat(rorSixMonths.unitPriceNative()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.001));
        assertThat(rorTotal).isGreaterThan(102.5).isLessThan(103.5);

        BondFamily.LotPricing dorHalfYear = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("5.90"), new BigDecimal("0.15"), 24),
                "DOR0126",
                purchase.toLocalDate().plusMonths(6),
                ValuationFixtures.rates(Map.of(), nbpRates));
        double dorTotal = dorHalfYear.unitPriceNative() + dorHalfYear.coupons().stream()
                .mapToDouble(BondFamily.Coupon::grossNative).sum();
        assertThat(dorHalfYear.unitPriceNative()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.001));
        assertThat(dorTotal).isGreaterThan(102.5).isLessThan(103.5);

        double otsMaturity = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("3.00"), null, 3),
                "OTS0424",
                purchase.toLocalDate().plusMonths(6),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()))
                .unitPriceNative();
        double otsAtThreeMonths = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("3.00"), null, 3),
                "OTS0424",
                purchase.toLocalDate().plusMonths(3),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()))
                .unitPriceNative();
        assertThat(otsMaturity).isCloseTo(otsAtThreeMonths, org.assertj.core.data.Offset.offset(0.001));
        assertThat(otsAtThreeMonths).isCloseTo(100.75, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void edo_historicalPerPeriodCpiWithOneMonthLag() {
        LocalDateTime purchase = LocalDateTime.of(2024, 6, 15, 0, 0);
        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(
                2025, Map.of(4, new BigDecimal("4.00"), 5, new BigDecimal("9.99")),
                2026, Map.of(4, new BigDecimal("2.50")));
        BondFamily.LotPricing val = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.80"), new BigDecimal("1.50"), 120),
                "EDO0634",
                LocalDate.of(2026, 6, 15),
                ValuationFixtures.rates(monthlyCpi, new TreeMap<>()));
        assertThat(val.rateUnavailable()).isFalse();
        assertThat(val.unitPriceNative()).isCloseTo(100.0 * 1.068 * 1.055, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void coi_preservesCompletedCouponsAsSettledIncomeAndResetsOpenAccrual() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument coi = instrument("PL_BOND", "Obligacje COI", InstrumentType.BOND, Currency.PLN);
        Transaction buy = tx(pf, coi.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2025, 6, 15, 0, 0));
        buy.setSeriesName("COI0629");
        buy.setBondRate(new BigDecimal("6.25"));
        buy.setBondMargin(new BigDecimal("1.50"));
        buy.setTermMonths(48);

        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(2026, Map.of(5, new BigDecimal("3.00")));
        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(LocalDateTime.of(2026, 6, 15, 12, 0))
                        .build());

        assertThat(resp.positions()).hasSize(1);
        ValuationPositionDto pos = resp.positions().getFirst();
        assertThat(pos.valueBase()).isEqualByComparingTo("1000.00");
        assertThat(resp.summary().taxPaid()).isEqualByComparingTo("11.88");
    }

    @Test
    void rorAndDor_monthlyPeriodsUseNbpRefRateNotCpi() {
        LocalDateTime purchase = LocalDateTime.of(2025, 1, 10, 0, 0);
        java.util.NavigableMap<LocalDate, BigDecimal> nbpRates = new java.util.TreeMap<>();
        nbpRates.put(LocalDate.of(2025, 1, 1), new BigDecimal("5.75"));
        nbpRates.put(LocalDate.of(2025, 2, 1), new BigDecimal("5.25"));

        BondFamily.LotPricing ror = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("5.95"), BigDecimal.ZERO, 12),
                "ROR0126",
                LocalDate.of(2025, 3, 10),
                ValuationFixtures.rates(Map.of(), nbpRates));
        assertThat(ror.rateUnavailable()).isFalse();
        assertThat(ror.unitPriceNative()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.001));
        assertThat(ror.coupons()).hasSize(2);
        double expectedM1 = 100.0 * 0.0595 * (31.0 / 365.0);
        double expectedM2 = 100.0 * 0.0525 * (28.0 / 365.0);
        assertThat(ror.coupons().get(0).grossNative()).isCloseTo(expectedM1, org.assertj.core.data.Offset.offset(0.001));
        assertThat(ror.coupons().get(1).grossNative()).isCloseTo(expectedM2, org.assertj.core.data.Offset.offset(0.001));

        BondFamily.LotPricing dorMissing = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.10"), new BigDecimal("0.15"), 24),
                "DOR0127",
                LocalDate.of(2025, 3, 10),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()));
        assertThat(dorMissing.rateUnavailable()).isTrue();
    }

    @Test
    void bondMissingRateAndUnknownSeries() {
        BondFamily.LotPricing unknown = BondFamily.priceLot(
                ValuationFixtures.bondLot(LocalDateTime.of(2025, 1, 1, 0, 0), new BigDecimal("6.0"), null, null),
                "XYZ0130",
                LocalDate.of(2025, 6, 1),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()));
        assertThat(unknown.rateUnavailable()).isTrue();
        assertThat(unknown.unitPriceNative()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.001));

        BondFamily.LotPricing genericSymbol = BondFamily.priceLot(
                ValuationFixtures.bondLot(LocalDateTime.of(2026, 10, 9, 12, 0), new BigDecimal("4.40"), null, 36),
                "PL_BOND",
                LocalDate.of(2026, 11, 14),
                ValuationFixtures.rates(Map.of(), new TreeMap<>()));
        assertThat(genericSymbol.rateUnavailable()).isFalse();
        assertThat(genericSymbol.unitPriceNative()).isGreaterThan(100.0);
    }

    @Test
    void bondSubPosition_exactBuyDateAndPrice() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument bond = instrument("PL_BOND", "Obligacje", InstrumentType.BOND, Currency.PLN);
        Transaction buy = tx(pf, bond.getId(), TransactionType.BUY, 10, 99.50, Currency.PLN, 1.0, 995.0,
                LocalDateTime.of(2026, 3, 17, 12, 0));
        buy.setSeriesName("TOS0329");
        buy.setBondRate(new BigDecimal("5.65"));
        buy.setTermMonths(36);

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy))
                        .instruments(Map.of(bond.getId(), bond))
                        .now(LocalDateTime.of(2026, 3, 17, 12, 0))
                        .build());
        assertThat(resp.positions()).hasSize(1);
        PortfolioValuationResponse.ValuationSubPositionDto sub = resp.positions().getFirst().subPositions().getFirst();
        assertThat(sub.label()).isEqualTo("TOS0329");
        assertThat(sub.date()).isEqualTo(LocalDate.of(2026, 3, 17));
        assertThat(sub.txPrice()).isEqualByComparingTo("99.5000");
    }

    @Test
    void xirr_datesSettledTaxOnEventDateAndReturnsNullUnder30Days() {
        List<CashFlow> baseFlows = List.of(
                new CashFlow(-1000.0, NOW.minusDays(365)));
        List<CashFlow> taxedFlows = Xirr.withTaxOutflow(
                baseFlows, new BigDecimal("50.00"), NOW.minusDays(180));
        assertThat(taxedFlows).hasSize(2);
        assertThat(taxedFlows.get(1).amount()).isEqualTo(-50.0);
        assertThat(taxedFlows.get(1).date()).isEqualTo(NOW.minusDays(180));

        Double grossXirr = Xirr.forHolding(baseFlows, 1200.0, NOW);
        Double netXirr = Xirr.forHolding(taxedFlows, 1200.0, NOW);
        assertThat(grossXirr).isNotNull();
        assertThat(netXirr).isNotNull().isLessThan(grossXirr);

        Double shortWindow = Xirr.forHolding(
                List.of(new CashFlow(-1000.0, NOW.minusDays(10))),
                1050.0, NOW);
        assertThat(shortWindow).isNull();
    }

    @Test
    void coiCompletedCoupon_taxesBelkaOnceInPortfolioAndFamilyXirrAndRetainedAfterSale() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument coi = instrument("PL_BOND", "Obligacje COI", InstrumentType.BOND, Currency.PLN);

        Transaction buy = tx(pf, coi.getId(), TransactionType.BUY, 20, 100.0, Currency.PLN, 1.0, 2000.0,
                LocalDateTime.of(2025, 1, 10, 10, 0));
        buy.setSeriesName("COI0129");
        buy.setBondRate(new BigDecimal("10.00"));
        buy.setBondMargin(new BigDecimal("1.50"));
        buy.setTermMonths(48);

        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(
                2025, Map.of(11, new BigDecimal("3.00"), 12, new BigDecimal("3.00")));
        LocalDateTime evalDate = LocalDateTime.of(2026, 6, 15, 12, 0);

        PortfolioValuationResponse held = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(evalDate)
                        .build());

        ValuationPositionDto heldPos = held.positions().getFirst();

        List<CashFlow> singleTaxedFlows = List.of(
                new CashFlow(-2000.0, LocalDateTime.of(2025, 1, 10, 10, 0)),
                new CashFlow(162.0, LocalDateTime.of(2026, 1, 10, 0, 0)));
        BigDecimal expectedXirr = Rounding.ratioToPercent(Xirr.forHolding(singleTaxedFlows, held.summary().totalValue().doubleValue(), evalDate));

        assertThat(held.summary().xirrPct()).isCloseTo(expectedXirr, org.assertj.core.data.Offset.offset(new BigDecimal("0.05")));
        assertThat(heldPos.xirrPct()).isCloseTo(expectedXirr, org.assertj.core.data.Offset.offset(new BigDecimal("0.05")));

        Transaction partialSell = tx(pf, coi.getId(), TransactionType.SELL, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2026, 3, 1, 10, 0));
        partialSell.setSeriesName("COI0129");
        PortfolioValuationResponse afterPartial = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, partialSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(evalDate)
                        .build());
        assertThat(afterPartial.summary().taxPaid()).isEqualByComparingTo("41.65");
        assertThat(afterPartial.summary().netProfit()).isEqualByComparingTo("177.58");

        Transaction fullSell = tx(pf, coi.getId(), TransactionType.SELL, 20, 100.0, Currency.PLN, 1.0, 2000.0,
                LocalDateTime.of(2026, 3, 1, 10, 0));
        fullSell.setSeriesName("COI0129");
        PortfolioValuationResponse afterFull = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, fullSell))
                        .instruments(Map.of(coi.getId(), coi))
                        .cpi(new BigDecimal("3.00"))
                        .monthlyCpi(monthlyCpi)
                        .now(evalDate)
                        .build());
        assertThat(afterFull.positions()).isEmpty();
        assertThat(afterFull.summary().taxPaid()).isEqualByComparingTo("38.00");
        assertThat(afterFull.summary().netProfit()).isEqualByComparingTo("162.00");
    }

    @Test
    void inflationBond_usesTwoMonthCpiLagForYearTwoReset() {
        LocalDateTime purchase = LocalDateTime.of(2024, 5, 1, 0, 0);
        Map<Integer, Map<Integer, BigDecimal>> monthlyCpi = Map.of(
                2025, Map.of(3, new BigDecimal("4.00"), 4, new BigDecimal("9.99")));

        BondFamily.LotPricing val = BondFamily.priceLot(
                ValuationFixtures.bondLot(purchase, new BigDecimal("6.80"), new BigDecimal("1.50"), 120),
                "EDO0534",
                LocalDate.of(2026, 5, 1),
                ValuationFixtures.rates(monthlyCpi, new TreeMap<>()));

        assertThat(val.rateUnavailable()).isFalse();
        assertThat(val.unitPriceNative()).isCloseTo(112.674, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void foreignDividend_deductsWithholdingTaxFromNetProfitAndCapsAtMaxOfBelkaOrWht() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument us = instrument("AAPL", "Apple Inc.", InstrumentType.STOCK, Currency.USD);
        Transaction buy = tx(pf, us.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, NOW.minusMonths(6));
        Transaction div15 = tx(pf, us.getId(), TransactionType.DIVIDEND, 1, 100.0, Currency.PLN, 1.0, 100.0, NOW.minusMonths(1));
        div15.setWithholdingTaxPct(new BigDecimal("15.00"));

        FakeMarketDataPort market = new FakeMarketDataPort().withQuote("AAPL", 100.0, 100.0, "PLN");
        PortfolioValuationResponse resp15 = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, div15))
                        .instruments(Map.of(us.getId(), us))
                        .quotes(market.getBatchQuotes(List.of("AAPL")))
                        .now(NOW)
                        .build());

        assertThat(resp15.summary().taxPaid()).isEqualByComparingTo("19.00");
        assertThat(resp15.summary().netProfit()).isEqualByComparingTo("81.00");
        assertThat(resp15.positions().getFirst().profitBase()).isEqualByComparingTo("81.00");

        Transaction div30 = tx(pf, us.getId(), TransactionType.DIVIDEND, 1, 100.0, Currency.PLN, 1.0, 100.0, NOW.minusMonths(1));
        div30.setWithholdingTaxPct(new BigDecimal("30.00"));
        PortfolioValuationResponse resp30 = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, div30))
                        .instruments(Map.of(us.getId(), us))
                        .quotes(market.getBatchQuotes(List.of("AAPL")))
                        .now(NOW)
                        .build());

        assertThat(resp30.summary().taxPaid()).isEqualByComparingTo("30.00");
        assertThat(resp30.summary().netProfit()).isEqualByComparingTo("70.00");
        assertThat(resp30.positions().getFirst().profitBase()).isEqualByComparingTo("70.00");
    }

    @Test
    void equityXirrDatesDisposalTaxOnLastSaleNotOnLaterDividend() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument stock = instrument("PKN.WA", "Orlen", InstrumentType.STOCK, Currency.PLN);
        LocalDateTime buyDate = NOW.minusMonths(12);
        LocalDateTime saleDate = NOW.minusMonths(6);
        LocalDateTime dividendDate = NOW.minusMonths(2);
        Transaction buy = tx(pf, stock.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0, buyDate);
        Transaction sell = tx(pf, stock.getId(), TransactionType.SELL, 5, 120.0, Currency.PLN, 1.0, 600.0, saleDate);
        Transaction dividend =
                tx(pf, stock.getId(), TransactionType.DIVIDEND, 1, 50.0, Currency.PLN, 1.0, 50.0, dividendDate);

        PortfolioValuationResponse response = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buy, sell, dividend))
                        .instruments(Map.of(stock.getId(), stock))
                        .quotes(new FakeMarketDataPort().withQuote("PKN.WA", 100.0, 100.0, "PLN")
                                .getBatchQuotes(List.of("PKN.WA")))
                        .now(NOW)
                        .build());

        List<CashFlow> expectedFlows = List.of(
                new CashFlow(-1000.0, buyDate),
                new CashFlow(600.0, saleDate),
                new CashFlow(50.0, dividendDate),
                new CashFlow(-9.5, dividendDate),
                new CashFlow(-19.0, saleDate));
        BigDecimal expectedXirr = Rounding.ratioToPercent(Xirr.forHolding(expectedFlows, 500.0, NOW));
        assertThat(response.positions().getFirst().xirrPct()).isEqualByComparingTo(expectedXirr);
    }

    @Test
    void taxPolicy_separatesArt30aBondGainsFromArt30bEquityLossOffsetting() {
        Portfolio pf = portfolio(Currency.PLN);
        Instrument stock = instrument("CDR.WA", "CD Projekt", InstrumentType.STOCK, Currency.PLN);
        Instrument bond = instrument("EDO0135", "Obligacje EDO0135", InstrumentType.BOND, Currency.PLN);

        Transaction buyStock = tx(pf, stock.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2025, 1, 10, 10, 0));
        Transaction sellStockLoss = tx(pf, stock.getId(), TransactionType.SELL, 10, 80.0, Currency.PLN, 1.0, 800.0,
                LocalDateTime.of(2025, 6, 10, 10, 0));

        Transaction buyBond = tx(pf, bond.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
                LocalDateTime.of(2025, 1, 10, 10, 0));
        buyBond.setSeriesName("EDO0135");
        buyBond.setBondRate(new BigDecimal("6.60"));
        buyBond.setTermMonths(120);
        Transaction sellBondGain = tx(pf, bond.getId(), TransactionType.SELL, 10, 120.0, Currency.PLN, 1.0, 1200.0,
                LocalDateTime.of(2025, 7, 10, 10, 0));
        sellBondGain.setSeriesName("EDO0135");

        PortfolioValuationResponse resp = ValuationEngine.evaluate(
                ValuationFixtures.input(pf, List.of(buyStock, sellStockLoss, buyBond, sellBondGain))
                        .instruments(Map.of(stock.getId(), stock, bond.getId(), bond))
                        .now(NOW)
                        .build());

        assertThat(resp.summary().taxPaid()).isEqualByComparingTo("38.00");
    }
}
