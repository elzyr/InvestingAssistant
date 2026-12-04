package pl.investassist.portfolio.valuation;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.investassist.portfolio.valuation.ValuationFixtures.bondTransaction;
import static pl.investassist.portfolio.valuation.ValuationFixtures.instrument;
import static pl.investassist.portfolio.valuation.ValuationFixtures.portfolio;
import static pl.investassist.portfolio.valuation.ValuationFixtures.transaction;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

class ValuationGoldenMasterTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 15, 12, 0);
  private static final Path GOLDEN_DIR = Path.of("src", "test", "resources", "golden");
  private static final JsonMapper MAPPER = JsonMapper.builder()
      .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
      .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
      .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
      .enable(SerializationFeature.INDENT_OUTPUT)
      .build();

  private record Scenario(
      Portfolio portfolio,
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      FakeMarketDataPort market,
      List<String> symbols,
      List<CurrencyPair> fxPairs,
      NavigableMap<LocalDate, BigDecimal> nbpRates) {}

  @Test
  void plnStocksWithPartialSaleAndDividends() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument pko = instrument("PKO.WA", "PKO BP", InstrumentType.STOCK, Currency.PLN, AssetCategory.PL_STOCKS);
    List<Transaction> transactions = List.of(
        transaction(portfolio, pko.getId(), TransactionType.BUY, 100, 50.0, Currency.PLN, 1.0, 5000.0,
            LocalDateTime.of(2025, 3, 10, 10, 0)),
        transaction(portfolio, pko.getId(), TransactionType.BUY, 50, 60.0, Currency.PLN, 1.0, 3000.0,
            LocalDateTime.of(2025, 9, 5, 10, 0)),
        transaction(portfolio, pko.getId(), TransactionType.SELL, 80, 70.0, Currency.PLN, 1.0, 5600.0,
            LocalDateTime.of(2026, 2, 12, 10, 0)),
        transaction(portfolio, pko.getId(), TransactionType.DIVIDEND, 1, 200.0, Currency.PLN, 1.0, 200.0,
            LocalDateTime.of(2025, 6, 20, 10, 0)),
        transaction(portfolio, pko.getId(), TransactionType.DIVIDEND, 1, 150.0, Currency.PLN, 1.0, 150.0,
            LocalDateTime.of(2026, 5, 30, 10, 0)));
    FakeMarketDataPort market = withInflation(new FakeMarketDataPort())
        .withQuote("PKO.WA", 72.0, 71.0, "PLN")
        .withHistory("PKO.WA", "PLN", Map.of(
            LocalDate.of(2025, 3, 10), new BigDecimal("50"),
            LocalDate.of(2025, 4, 30), new BigDecimal("52"),
            LocalDate.of(2025, 6, 30), new BigDecimal("55"),
            LocalDate.of(2025, 9, 5), new BigDecimal("60"),
            LocalDate.of(2025, 12, 31), new BigDecimal("64"),
            LocalDate.of(2026, 2, 12), new BigDecimal("70"),
            LocalDate.of(2026, 4, 30), new BigDecimal("69"),
            LocalDate.of(2026, 6, 12), new BigDecimal("71")));
    verify("pln_stocks", new Scenario(
        portfolio, transactions, Map.of(pko.getId(), pko), market, List.of("PKO.WA"), List.of(), new TreeMap<>()));
  }

  @Test
  void usdStockWithFx() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument apple = instrument("AAPL", "Apple", InstrumentType.STOCK, Currency.USD, AssetCategory.US_STOCKS);
    Transaction dividend = transaction(portfolio, apple.getId(), TransactionType.DIVIDEND, 1, 12.0, Currency.USD,
        4.1, 49.2, LocalDateTime.of(2026, 3, 15, 10, 0));
    dividend.setWithholdingTaxPct(new BigDecimal("15"));
    List<Transaction> transactions = List.of(
        transaction(portfolio, apple.getId(), TransactionType.BUY, 10, 150.0, Currency.USD, 4.0, 6000.0,
            LocalDateTime.of(2025, 4, 2, 10, 0)),
        transaction(portfolio, apple.getId(), TransactionType.BUY, 5, 180.0, Currency.USD, 4.2, 3780.0,
            LocalDateTime.of(2025, 11, 10, 10, 0)),
        transaction(portfolio, apple.getId(), TransactionType.SELL, 4, 190.0, Currency.USD, 4.1, 3116.0,
            LocalDateTime.of(2026, 1, 20, 10, 0)),
        dividend);
    FakeMarketDataPort market = withInflation(new FakeMarketDataPort())
        .withQuote("AAPL", 200.0, 198.0, "USD")
        .withHistory("AAPL", "USD", Map.of(
            LocalDate.of(2025, 4, 2), new BigDecimal("150"),
            LocalDate.of(2025, 8, 1), new BigDecimal("165"),
            LocalDate.of(2025, 11, 10), new BigDecimal("180"),
            LocalDate.of(2026, 1, 20), new BigDecimal("190"),
            LocalDate.of(2026, 4, 30), new BigDecimal("195"),
            LocalDate.of(2026, 6, 12), new BigDecimal("199")))
        .withFx("USD", "PLN", 3.9, Map.of(
            LocalDate.of(2025, 3, 1), new BigDecimal("4.0"),
            LocalDate.of(2025, 7, 1), new BigDecimal("3.9"),
            LocalDate.of(2025, 11, 10), new BigDecimal("4.2"),
            LocalDate.of(2026, 3, 1), new BigDecimal("4.0"),
            LocalDate.of(2026, 6, 1), new BigDecimal("3.95")));
    verify("usd_stock", new Scenario(
        portfolio, transactions, Map.of(apple.getId(), apple), market, List.of("AAPL"),
        List.of(new CurrencyPair("USD", "PLN")), new TreeMap<>()));
  }

  @Test
  void edoAndCoiWithPartialRedemptionAndCoupons() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument edo = instrument("EDO", "Obligacje EDO", InstrumentType.BOND, Currency.PLN);
    Instrument coi = instrument("COI", "Obligacje COI", InstrumentType.BOND, Currency.PLN);
    List<Transaction> transactions = List.of(
        bondTransaction(portfolio, edo, TransactionType.BUY, 20, 100, LocalDateTime.of(2025, 1, 10, 10, 0),
            "EDO0135", "6.60", "2.00", 120),
        bondTransaction(portfolio, edo, TransactionType.BUY, 10, 100, LocalDateTime.of(2026, 2, 10, 10, 0),
            "EDO0236", "6.80", "2.00", 120),
        bondTransaction(portfolio, coi, TransactionType.BUY, 30, 100, LocalDateTime.of(2025, 1, 10, 10, 0),
            "COI0128", "6.00", "1.25", 48),
        bondTransaction(portfolio, coi, TransactionType.SELL, 10, 101.5, LocalDateTime.of(2026, 3, 5, 10, 0),
            "COI0128", null, null, null));
    FakeMarketDataPort market = withInflation(new FakeMarketDataPort());
    verify("edo_coi", new Scenario(
        portfolio, transactions, Map.of(edo.getId(), edo, coi.getId(), coi), market, List.of(), List.of(),
        new TreeMap<>()));
  }

  @Test
  void rorAndDorUseNbpReferenceRate() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument ror = instrument("ROR", "Obligacje ROR", InstrumentType.BOND, Currency.PLN);
    Instrument dor = instrument("DOR", "Obligacje DOR", InstrumentType.BOND, Currency.PLN);
    List<Transaction> transactions = List.of(
        bondTransaction(portfolio, ror, TransactionType.BUY, 25, 100, LocalDateTime.of(2025, 6, 1, 10, 0),
            "ROR0626", "5.75", "0.00", 12),
        bondTransaction(portfolio, dor, TransactionType.BUY, 40, 100, LocalDateTime.of(2025, 3, 15, 10, 0),
            "DOR0327", "5.90", "0.15", 24));
    NavigableMap<LocalDate, BigDecimal> nbpRates = new TreeMap<>(Map.of(
        LocalDate.of(2025, 1, 1), new BigDecimal("5.75"),
        LocalDate.of(2025, 10, 1), new BigDecimal("5.50"),
        LocalDate.of(2025, 11, 6), new BigDecimal("5.25"),
        LocalDate.of(2026, 1, 1), new BigDecimal("5.00"),
        LocalDate.of(2026, 3, 1), new BigDecimal("4.75")));
    verify("ror_dor", new Scenario(
        portfolio, transactions, Map.of(ror.getId(), ror, dor.getId(), dor), withInflation(new FakeMarketDataPort()),
        List.of(), List.of(), nbpRates));
  }

  @Test
  void closedPositionsAndOrphanDividends() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument closed = instrument("CDR.WA", "CD Projekt", InstrumentType.STOCK, Currency.PLN, AssetCategory.PL_STOCKS);
    Instrument open = instrument("KGH.WA", "KGHM", InstrumentType.STOCK, Currency.PLN, AssetCategory.PL_STOCKS);
    Instrument orphan = instrument("ORPH.WA", "Orphan", InstrumentType.STOCK, Currency.PLN);
    Instrument orphanBond = instrument("OTS", "Obligacje OTS", InstrumentType.BOND, Currency.PLN);
    Transaction bondDividend = bondTransaction(portfolio, orphanBond, TransactionType.DIVIDEND, 1, 30,
        LocalDateTime.of(2026, 1, 15, 10, 0), "OTS0126", null, null, null);
    List<Transaction> transactions = List.of(
        transaction(portfolio, closed.getId(), TransactionType.BUY, 20, 300.0, Currency.PLN, 1.0, 6000.0,
            LocalDateTime.of(2025, 2, 3, 10, 0)),
        transaction(portfolio, closed.getId(), TransactionType.SELL, 20, 350.0, Currency.PLN, 1.0, 7000.0,
            LocalDateTime.of(2025, 8, 4, 10, 0)),
        transaction(portfolio, closed.getId(), TransactionType.DIVIDEND, 1, 40.0, Currency.PLN, 1.0, 40.0,
            LocalDateTime.of(2025, 9, 1, 10, 0)),
        transaction(portfolio, open.getId(), TransactionType.BUY, 10, 100.0, Currency.PLN, 1.0, 1000.0,
            LocalDateTime.of(2025, 10, 1, 10, 0)),
        transaction(portfolio, orphan.getId(), TransactionType.DIVIDEND, 1, 80.0, Currency.PLN, 1.0, 80.0,
            LocalDateTime.of(2025, 11, 20, 10, 0)),
        bondDividend);
    FakeMarketDataPort market = withInflation(new FakeMarketDataPort())
        .withQuote("KGH.WA", 120.0, 118.0, "PLN")
        .withHistory("KGH.WA", "PLN", Map.of(
            LocalDate.of(2025, 10, 1), new BigDecimal("100"),
            LocalDate.of(2026, 1, 15), new BigDecimal("110"),
            LocalDate.of(2026, 5, 29), new BigDecimal("118")))
        .withHistory("CDR.WA", "PLN", Map.of(
            LocalDate.of(2025, 2, 3), new BigDecimal("300"),
            LocalDate.of(2025, 8, 4), new BigDecimal("350")));
    verify("closed_and_orphans", new Scenario(
        portfolio, transactions,
        Map.of(closed.getId(), closed, open.getId(), open, orphan.getId(), orphan, orphanBond.getId(), orphanBond),
        market, List.of("KGH.WA", "CDR.WA"), List.of(), new TreeMap<>()));
  }

  @Test
  void lossesFromPreviousYears() throws IOException {
    Portfolio portfolio = portfolio(Currency.PLN);
    Instrument loser = instrument("LOS.WA", "Loser", InstrumentType.STOCK, Currency.PLN, AssetCategory.PL_STOCKS);
    Instrument winner = instrument("WIN.WA", "Winner", InstrumentType.STOCK, Currency.PLN, AssetCategory.PL_STOCKS);
    List<Transaction> transactions = List.of(
        transaction(portfolio, loser.getId(), TransactionType.BUY, 100, 100.0, Currency.PLN, 1.0, 10000.0,
            LocalDateTime.of(2022, 3, 1, 10, 0)),
        transaction(portfolio, loser.getId(), TransactionType.SELL, 100, 70.0, Currency.PLN, 1.0, 7000.0,
            LocalDateTime.of(2023, 4, 1, 10, 0)),
        transaction(portfolio, winner.getId(), TransactionType.BUY, 50, 100.0, Currency.PLN, 1.0, 5000.0,
            LocalDateTime.of(2023, 6, 1, 10, 0)),
        transaction(portfolio, winner.getId(), TransactionType.SELL, 25, 160.0, Currency.PLN, 1.0, 4000.0,
            LocalDateTime.of(2024, 5, 10, 10, 0)),
        transaction(portfolio, winner.getId(), TransactionType.SELL, 10, 150.0, Currency.PLN, 1.0, 1500.0,
            LocalDateTime.of(2025, 7, 1, 10, 0)));
    FakeMarketDataPort market = withInflation(new FakeMarketDataPort())
        .withQuote("WIN.WA", 140.0, 139.0, "PLN")
        .withHistory("WIN.WA", "PLN", Map.of(
            LocalDate.of(2023, 6, 1), new BigDecimal("100"),
            LocalDate.of(2024, 5, 10), new BigDecimal("160"),
            LocalDate.of(2025, 7, 1), new BigDecimal("150"),
            LocalDate.of(2026, 6, 12), new BigDecimal("141")))
        .withHistory("LOS.WA", "PLN", Map.of(
            LocalDate.of(2022, 3, 1), new BigDecimal("100"),
            LocalDate.of(2023, 4, 1), new BigDecimal("70")));
    verify("previous_losses", new Scenario(
        portfolio, transactions, Map.of(loser.getId(), loser, winner.getId(), winner), market,
        List.of("WIN.WA", "LOS.WA"), List.of(), new TreeMap<>()));
  }

  private static FakeMarketDataPort withInflation(FakeMarketDataPort market) {
    market.withCurrentCpi(new BigDecimal("3.6"));
    for (int year = 2021; year <= 2026; year++) {
      int lastMonth = year == 2026 ? 4 : 12;
      for (int month = 1; month <= lastMonth; month++) {
        market.withMonthlyCpi(year, month, 2.5 + ((year * 7 + month * 3) % 40) / 10.0);
      }
    }
    return market;
  }

  private void verify(String name, Scenario scenario) throws IOException {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("valuationNetto", valuation(scenario, TaxMode.NETTO));
    result.put("valuationBrutto", valuation(scenario, TaxMode.BRUTTO));
    result.put("timelineOneYear", timeline(scenario, Timeframe.ONE_YEAR, TaxMode.NETTO));
    result.put("timelineMax", timeline(scenario, Timeframe.MAX, TaxMode.NETTO));
    result.put("timelineMaxBrutto", timeline(scenario, Timeframe.MAX, TaxMode.BRUTTO));
    result.put("reportCurrentYear", report(scenario, 2026));
    result.put("reportPreviousYear", report(scenario, 2025));
    String actual = MAPPER.writeValueAsString(result).replace("\r\n", "\n") + "\n";

    Path file = GOLDEN_DIR.resolve(name + ".json");
    if (Boolean.getBoolean("golden.update") || !Files.exists(file)) {
      Files.createDirectories(GOLDEN_DIR);
      Files.writeString(file, actual);
      return;
    }
    assertThat(actual).isEqualTo(Files.readString(file).replace("\r\n", "\n"));
  }

  private static Object valuation(Scenario scenario, TaxMode taxMode) {
    return ValuationEngine.evaluate(
        input(scenario, taxMode).histories(Map.of()).build());
  }

  private static Object timeline(Scenario scenario, Timeframe timeframe, TaxMode taxMode) {
    return subsample(MAPPER.valueToTree(TimelineEngine.build(input(scenario, taxMode).build(), timeframe)));
  }

  // Keep first, last and every 12th point
  private static JsonNode subsample(JsonNode timeline) {
    ObjectNode copy = ((ObjectNode) timeline).deepCopy();
    JsonNode points = copy.get("points");
    if (points == null || !points.isArray()) {
      return copy;
    }
    ArrayNode kept = MAPPER.createArrayNode();
    for (int i = 0; i < points.size(); i++) {
      if (i == 0 || i == points.size() - 1 || i % 12 == 0) {
        kept.add(points.get(i));
      }
    }
    copy.set("points", kept);
    return copy;
  }

  private static Object report(Scenario scenario, int year) {
    return AnnualReportEngine.build(input(scenario, TaxMode.NETTO).build(), year);
  }

  private static ValuationInputBuilder input(Scenario scenario, TaxMode taxMode) {
    return ValuationFixtures.input(scenario.portfolio(), scenario.transactions())
        .instruments(scenario.instruments())
        .quotes(scenario.market().getBatchQuotes(scenario.symbols()))
        .histories(scenario.market().getBatchHistory(scenario.symbols(), LocalDate.of(2020, 1, 1)))
        .fx(fx(scenario))
        .inflation(scenario.market().getInflation())
        .nbpRates(scenario.nbpRates())
        .taxMode(taxMode)
        .now(NOW);
  }

  private static Map<String, FxSeries> fx(Scenario scenario) {
    return scenario.market().getBatchFxHistory(
        scenario.fxPairs(), LocalDate.of(2020, 1, 1), LocalDate.of(2026, 6, 15));
  }
}
