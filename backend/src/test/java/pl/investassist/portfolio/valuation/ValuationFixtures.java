package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.config.ClockConfig;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

final class ValuationFixtures {

  private ValuationFixtures() {}

  static Portfolio portfolio(Currency baseCurrency) {
    Portfolio portfolio = new Portfolio();
    portfolio.setId(UUID.nameUUIDFromBytes("portfolio".getBytes()));
    portfolio.setUserId(UUID.nameUUIDFromBytes("user".getBytes()));
    portfolio.setName("Test Portfolio");
    portfolio.setBaseCurrency(baseCurrency);
    return portfolio;
  }

  static double twr(double[]... periods) {
    TimeWeightedReturn twr = new TimeWeightedReturn();
    for (double[] period : periods) {
      twr.reset(BigDecimal.valueOf(period[0]), BigDecimal.ZERO, BigDecimal.ZERO);
      twr.record(BigDecimal.valueOf(period[1]), BigDecimal.valueOf(period[2]), BigDecimal.ZERO);
    }
    return twr.compound();
  }

  static Position.Lot bondLot(
      LocalDateTime purchaseDate, BigDecimal rate, BigDecimal margin, Integer termMonths) {
    Transaction transaction = transaction(
        portfolio(Currency.PLN),
        UUID.nameUUIDFromBytes("bond".getBytes()),
        TransactionType.BUY,
        1,
        100.0,
        Currency.PLN,
        1.0,
        100.0,
        purchaseDate);
    transaction.setBondRate(rate);
    transaction.setBondMargin(margin);
    transaction.setTermMonths(termMonths);
    return new Position.Lot(
        transaction, BigDecimal.ONE, BigDecimal.valueOf(100), BigDecimal.valueOf(100), BigDecimal.valueOf(100));
  }

  static MarketSnapshot rates(
      java.util.Map<Integer, java.util.Map<Integer, BigDecimal>> monthlyCpi,
      java.util.NavigableMap<java.time.LocalDate, BigDecimal> nbpRates) {
    return new MarketSnapshot(
        null, null, null, null,
        new pl.investassist.marketdata.model.InflationSnapshot(null, monthlyCpi), nbpRates,
        LocalDateTime.now(ClockConfig.WARSAW), false);
  }

  static ValuationInputBuilder input(Portfolio portfolio, List<Transaction> transactions) {
    return new ValuationInputBuilder(portfolio, transactions);
  }

  static Instrument instrument(String symbol, String name, InstrumentType type, Currency currency) {
    return instrument(symbol, name, type, currency, null);
  }

  static Instrument instrument(
      String symbol, String name, InstrumentType type, Currency currency, AssetCategory category) {
    Instrument instrument = new Instrument();
    instrument.setId(UUID.nameUUIDFromBytes(symbol.getBytes()));
    instrument.setSymbol(symbol);
    instrument.setName(name);
    instrument.setType(type);
    instrument.setCurrency(currency);
    instrument.setAssetCategory(category);
    return instrument;
  }

  static Transaction transaction(
      Portfolio portfolio,
      UUID instrumentId,
      TransactionType type,
      double quantity,
      double price,
      Currency currency,
      double exchangeRate,
      double baseAmount,
      LocalDateTime executedAt) {
    Transaction transaction = new Transaction();
    transaction.setId(UUID.nameUUIDFromBytes(
        (instrumentId + "|" + type + "|" + executedAt + "|" + quantity + "|" + price).getBytes()));
    transaction.setPortfolio(portfolio);
    transaction.setInstrumentId(instrumentId);
    transaction.setTransactionType(type);
    transaction.setQuantity(BigDecimal.valueOf(quantity));
    transaction.setPrice(BigDecimal.valueOf(price));
    transaction.setCommission(BigDecimal.ZERO);
    transaction.setCurrency(currency);
    transaction.setExchangeRate(BigDecimal.valueOf(exchangeRate));
    transaction.setBaseAmount(BigDecimal.valueOf(baseAmount));
    transaction.setExchangeRateToBase(
        currency == portfolio.getBaseCurrency() ? BigDecimal.ONE : BigDecimal.valueOf(exchangeRate));
    transaction.setExecutedAt(executedAt);
    return transaction;
  }

  static Transaction bondTransaction(
      Portfolio portfolio,
      Instrument bond,
      TransactionType type,
      double quantity,
      double price,
      LocalDateTime executedAt,
      String seriesName,
      String rate,
      String margin,
      Integer termMonths) {
    Transaction transaction = transaction(
        portfolio, bond.getId(), type, quantity, price, Currency.PLN, 1.0, quantity * price, executedAt);
    transaction.setSeriesName(seriesName);
    transaction.setBondRate(rate != null ? new BigDecimal(rate) : null);
    transaction.setBondMargin(margin != null ? new BigDecimal(margin) : null);
    transaction.setTermMonths(termMonths);
    return transaction;
  }
}
