package pl.investassist.portfolio.valuation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.portfolio.dto.response.AnnualReportResponse;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

class PortfolioPerformanceRegressionTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 31, 14, 0);

    private final Portfolio portfolio = portfolio(Currency.PLN);
    private final Instrument etf = instrument("ETF.WA", InstrumentType.ETF);

    // 1 unit gains 10%, then a large deposit arrives right before month end
    private final List<Transaction> lateDeposit = List.of(
            buy(portfolio, etf, "1", "100", LocalDate.of(2026, 1, 2)),
            buy(portfolio, etf, "100", "110", LocalDate.of(2026, 1, 30)));

    private final FakeMarketDataPort market = new FakeMarketDataPort()
            .withQuote("ETF.WA", 110.0, 110.0, "PLN")
            .withHistory("ETF.WA", "PLN", Map.of(
                    LocalDate.of(2026, 1, 2), new BigDecimal("100"),
                    LocalDate.of(2026, 1, 15), new BigDecimal("110")));

    @Test
    void annualTwrIsNotDilutedByLateMonthDeposit() {
        AnnualReportResponse report = AnnualReportEngine.build(
                portfolio, lateDeposit, Map.of(etf.getId(), etf),
                market.getBatchQuotes(List.of("ETF.WA")),
                market.getBatchHistory(List.of("ETF.WA"), LocalDate.of(2026, 1, 1)),
                Map.of(), null, 2026, TaxMode.BRUTTO, NOW);

        assertThat(report.ytdTwrPct()).isEqualByComparingTo("10.00");
    }

    @Test
    void timelinePeriodPercentIncludesDepositsInItsBase() {
        // The first unit is already held when the period starts
        List<Transaction> heldBefore = List.of(
                buy(portfolio, etf, "1", "100", LocalDate.of(2025, 12, 30)),
                lateDeposit.getLast());
        FakeMarketDataPort prices = new FakeMarketDataPort()
                .withHistory("ETF.WA", "PLN", Map.of(
                        LocalDate.of(2025, 12, 30), new BigDecimal("100"),
                        LocalDate.of(2026, 1, 15), new BigDecimal("110")));

        PortfolioTimelineResponse timeline = TimelineEngine.build(
                portfolio, heldBefore, Map.of(etf.getId(), etf),
                market.getBatchQuotes(List.of("ETF.WA")),
                prices.getBatchHistory(List.of("ETF.WA"), LocalDate.of(2025, 12, 1)),
                Map.of(), null, Timeframe.YTD, TaxMode.BRUTTO, NOW);

        // 10 PLN gain on 100 + 11000 PLN of capital, not on the first 100 PLN
        assertThat(timeline.periodProfitPct()).isEqualByComparingTo("0.09");
    }

    @Test
    void completedCouponsUseTheRateOfTheirPayoutDate() {
        Portfolio eur = portfolio(Currency.EUR);
        Instrument bond = instrument("PL_BOND", InstrumentType.BOND);
        Transaction purchase = buy(eur, bond, "10", "100", LocalDate.of(2024, 1, 10));
        purchase.setSeriesName("COI0128");
        purchase.setBondRate(new BigDecimal("6.50"));
        purchase.setBondMargin(new BigDecimal("1.25"));
        purchase.setTermMonths(48);
        purchase.setBaseAmount(new BigDecimal("230"));
        PortfolioLedger.IncrementalLedger ledger =
                new PortfolioLedger.IncrementalLedger(Map.of(bond.getId(), bond));
        ledger.apply(purchase);

        FakeMarketDataPort fx = new FakeMarketDataPort().withFx("PLN", "EUR", 0.5, Map.of(
                LocalDate.of(2024, 1, 1), new BigDecimal("0.20"),
                LocalDate.of(2026, 1, 1), new BigDecimal("0.25"),
                LocalDate.of(2026, 1, 31), new BigDecimal("0.50")));
        var series = fx.getBatchFxHistory(
                List.of(new pl.investassist.marketdata.port.MarketDataPort.CurrencyPair("PLN", "EUR")),
                LocalDate.of(2024, 1, 1), NOW.toLocalDate());
        Map<Integer, Map<Integer, BigDecimal>> cpi = Map.of(
                2024, yearOf("4.0"), 2025, yearOf("4.0"), 2026, yearOf("4.0"));
        ValuationContext ctx = new ValuationContext(
                Map.of(bond.getId(), bond), Map.of(), Map.of(), series, null, cpi,
                new java.util.TreeMap<>(), "EUR", false, NOW.toLocalDate(), NOW);

        var step = PortfolioStepValuator.evaluate(ledger, ctx, true, true, false);

        var nativeCoupons = ValuationSupport.evaluateBondLotsNative(
                ledger.accumulators().values().iterator().next().allLots(),
                NOW, cpi, new java.util.TreeMap<>(), "COI0128").couponFlowsNative();
        assertThat(nativeCoupons).hasSize(2);
        double expected = nativeCoupons.getFirst().amount() * 0.20
                + nativeCoupons.getLast().amount() * 0.25;
        assertThat(step.completedBondCouponsBase().doubleValue()).isCloseTo(expected, within(0.01));
    }

    @Test
    void realProfitKeepsCpiPathWhenCurrentMonthIsNotPublishedYet() {
        Map<Integer, Map<Integer, BigDecimal>> published =
                Map.of(2025, yearOf("5.0"));
        List<MetricsCalculator.CashFlow> flows = List.of(
                new MetricsCalculator.CashFlow(-1000, LocalDateTime.of(2025, 1, 1, 0, 0)));

        Double hurdle = MetricsCalculator.compoundCpiPathHurdle(
                flows, published, LocalDateTime.of(2026, 1, 31, 0, 0));
        Double tooOld = MetricsCalculator.compoundCpiPathHurdle(
                flows, published, LocalDateTime.of(2026, 6, 30, 0, 0));

        assertThat(hurdle).isNotNull().isGreaterThan(1050.0);
        assertThat(tooOld).isNull();
    }

    private static Map<Integer, BigDecimal> yearOf(String value) {
        Map<Integer, BigDecimal> months = new java.util.HashMap<>();
        for (int month = 1; month <= 12; month++) {
            months.put(month, new BigDecimal(value));
        }
        return months;
    }

    private static Portfolio portfolio(Currency base) {
        Portfolio portfolio = new Portfolio();
        portfolio.setId(UUID.randomUUID());
        portfolio.setUserId(UUID.randomUUID());
        portfolio.setBaseCurrency(base);
        return portfolio;
    }

    private static Instrument instrument(String symbol, InstrumentType type) {
        Instrument instrument = new Instrument();
        instrument.setId(UUID.randomUUID());
        instrument.setSymbol(symbol);
        instrument.setName(symbol);
        instrument.setType(type);
        instrument.setCurrency(Currency.PLN);
        return instrument;
    }

    private static Transaction buy(
            Portfolio portfolio, Instrument instrument, String quantity, String price, LocalDate date) {
        Transaction tx = new Transaction();
        tx.setId(UUID.randomUUID());
        tx.setPortfolio(portfolio);
        tx.setInstrumentId(instrument.getId());
        tx.setTransactionType(TransactionType.BUY);
        tx.setQuantity(new BigDecimal(quantity));
        tx.setPrice(new BigDecimal(price));
        tx.setCommission(BigDecimal.ZERO);
        tx.setCurrency(Currency.PLN);
        tx.setExchangeRate(BigDecimal.ONE);
        tx.setBaseAmount(new BigDecimal(quantity).multiply(new BigDecimal(price)));
        tx.setExecutedAt(date.atTime(10, 0));
        return tx;
    }
}
