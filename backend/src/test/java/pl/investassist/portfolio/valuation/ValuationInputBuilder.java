package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.UUID;
import pl.investassist.config.ClockConfig;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;

final class ValuationInputBuilder {

  private final Portfolio portfolio;
  private final List<Transaction> transactions;
  private Map<UUID, Instrument> instruments;
  private Map<String, MarketQuote> quotes;
  private Map<String, PriceHistory> histories;
  private Map<String, FxSeries> fx;
  private BigDecimal cpi;
  private Map<Integer, Map<Integer, BigDecimal>> monthlyCpi;
  private InflationSnapshot inflation;
  private NavigableMap<LocalDate, BigDecimal> nbpRates;
  private TaxMode taxMode = TaxMode.NETTO;
  private LocalDateTime now = LocalDateTime.now(ClockConfig.WARSAW);

  ValuationInputBuilder(Portfolio portfolio, List<Transaction> transactions) {
    this.portfolio = portfolio;
    this.transactions = transactions;
  }

  ValuationInputBuilder instruments(Map<UUID, Instrument> instruments) {
    this.instruments = instruments;
    return this;
  }

  ValuationInputBuilder quotes(Map<String, MarketQuote> quotes) {
    this.quotes = quotes;
    return this;
  }

  ValuationInputBuilder histories(Map<String, PriceHistory> histories) {
    this.histories = histories;
    return this;
  }

  ValuationInputBuilder fx(Map<String, FxSeries> fx) {
    this.fx = fx;
    return this;
  }

  ValuationInputBuilder cpi(BigDecimal cpi) {
    this.cpi = cpi;
    return this;
  }

  ValuationInputBuilder monthlyCpi(Map<Integer, Map<Integer, BigDecimal>> monthlyCpi) {
    this.monthlyCpi = monthlyCpi;
    return this;
  }

  ValuationInputBuilder inflation(InflationSnapshot inflation) {
    this.inflation = inflation;
    return this;
  }

  ValuationInputBuilder nbpRates(NavigableMap<LocalDate, BigDecimal> nbpRates) {
    this.nbpRates = nbpRates;
    return this;
  }

  ValuationInputBuilder taxMode(TaxMode taxMode) {
    this.taxMode = taxMode;
    return this;
  }

  ValuationInputBuilder now(LocalDateTime now) {
    this.now = now;
    return this;
  }

  ValuationInput build() {
    InflationSnapshot resolvedInflation =
        inflation != null ? inflation : new InflationSnapshot(cpi, monthlyCpi);
    MarketSnapshot market = new MarketSnapshot(
        instruments, quotes, histories, fx, resolvedInflation, nbpRates, now, false);
    return new ValuationInput(portfolio, transactions, market, taxMode);
  }
}
