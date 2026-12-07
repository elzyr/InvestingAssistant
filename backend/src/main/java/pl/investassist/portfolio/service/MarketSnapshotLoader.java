package pl.investassist.portfolio.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.util.AsyncFutureUtils;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.marketdata.port.CurrencyDataPort;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.marketdata.port.PriceDataPort;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.valuation.MarketRequirements;
import pl.investassist.portfolio.valuation.MarketSnapshot;
import pl.investassist.portfolio.valuation.Timeframe;

@Component
class MarketSnapshotLoader {

  private static final Logger log = LoggerFactory.getLogger(MarketSnapshotLoader.class);

  private final PriceDataPort priceDataPort;
  private final CurrencyDataPort currencyDataPort;
  private final MarketAnalyticsPort marketAnalyticsPort;

  MarketSnapshotLoader(
      PriceDataPort priceDataPort,
      CurrencyDataPort currencyDataPort,
      MarketAnalyticsPort marketAnalyticsPort) {
    this.priceDataPort = priceDataPort;
    this.currencyDataPort = currencyDataPort;
    this.marketAnalyticsPort = marketAnalyticsPort;
  }

  sealed interface Scope {

    record Valuation() implements Scope {}

    record Timeline(Timeframe timeframe) implements Scope {}

    record AnnualReport(int year) implements Scope {}

    /** Annual report for a future year has nothing to load. */
    default boolean isBeyond(LocalDate today) {
      return this instanceof AnnualReport report && report.year() > today.getYear();
    }
  }

  private record MarketDataBatch(
      Map<String, MarketQuote> quotes,
      Map<String, PriceHistory> histories,
      InflationSnapshot inflation,
      NavigableMap<LocalDate, BigDecimal> nbpReferenceRates,
      boolean historyUnavailable,
      LocalDate effectiveHistoryEnd) {}

  MarketSnapshot load(
      Portfolio portfolio,
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      Scope scope,
      LocalDateTime now) {
    return load(portfolio, transactions, instruments, scope, now, Set.of());
  }

  MarketSnapshot load(
      Portfolio portfolio,
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      Scope scope,
      LocalDateTime now,
      Set<Currency> extraTargetCurrencies) {
    LocalDate today = now.toLocalDate();
    String baseCurrency = portfolio.getBaseCurrency().name();
    MarketRequirements requirements = scope instanceof Scope.Valuation
        ? MarketRequirements.forOpenPositions(transactions, instruments, baseCurrency, today)
        : MarketRequirements.forFullHistory(transactions, instruments, baseCurrency, today);
    LocalDate historyStart = historyStart(scope, transactions, today);
    MarketDataBatch marketData = fetchMarketData(requirements, scope, historyStart, today);
    Map<String, FxSeries> fxSeries =
        fetchFxSeries(
            requirements,
            instruments,
            marketData,
            baseCurrency,
            historyStart,
            extraTargetCurrencies);

    return new MarketSnapshot(
        instruments,
        marketData.quotes(),
        marketData.histories(),
        fxSeries,
        marketData.inflation(),
        marketData.nbpReferenceRates(),
        now,
        marketData.historyUnavailable());
  }

  /** Requested history start with FX margin applied; null for the current valuation. */
  private static LocalDate historyStart(Scope scope, List<Transaction> transactions, LocalDate today) {
    return switch (scope) {
      case Scope.Valuation valuation -> null;
      case Scope.Timeline timeline -> {
        LocalDate earliest = transactions.stream()
            .map(Transaction::getExecutedAt)
            .filter(Objects::nonNull)
            .map(LocalDateTime::toLocalDate)
            .min(LocalDate::compareTo)
            .orElse(today);
        yield MarketRequirements.withFxMargin(timeline.timeframe().resolveStartDate(today, earliest));
      }
      case Scope.AnnualReport report ->
          MarketRequirements.withFxMargin(LocalDate.of(report.year() - 1, 12, 31));
    };
  }

  private static LocalDate historyEnd(Scope scope, LocalDate today) {
    if (scope instanceof Scope.AnnualReport report) {
      LocalDate yearEnd = LocalDate.of(report.year(), 12, 31);
      return yearEnd.isBefore(today) ? yearEnd : today;
    }
    return today;
  }

  private MarketDataBatch fetchMarketData(
      MarketRequirements requirements, Scope scope, LocalDate requestedStart, LocalDate today) {
    Set<String> quoteKeys = requirements.equityQuoteKeys();
    boolean needQuotes = !quoteKeys.isEmpty()
        && !(scope instanceof Scope.AnnualReport report && report.year() != today.getYear());
    boolean needHistory = !quoteKeys.isEmpty() && !(scope instanceof Scope.Valuation);
    boolean needNbpRates = requirements.hasBonds();
    LocalDate historyEnd = historyEnd(scope, today);
    LocalDate historyStart = requestedStart != null ? requestedStart : today.minusDays(30);
    if (historyStart.isAfter(historyEnd)) {
      historyStart = historyEnd;
    }

    if (!needQuotes && !needHistory && !needNbpRates) {
      return new MarketDataBatch(Map.of(), Map.of(), fetchInflation(), new TreeMap<>(), false, historyEnd);
    }

    AtomicBoolean historyUnavailable = new AtomicBoolean(false);
    final LocalDate queryHistoryStart = historyStart;
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      CompletableFuture<Map<String, MarketQuote>> quotesFuture = needQuotes
          ? CompletableFuture.supplyAsync(() -> fetchQuotes(quoteKeys), executor)
          : CompletableFuture.completedFuture(Map.of());
      CompletableFuture<Map<String, PriceHistory>> historyFuture = needHistory
          ? CompletableFuture.supplyAsync(
              () -> fetchHistory(quoteKeys, queryHistoryStart, historyUnavailable), executor)
          : CompletableFuture.completedFuture(Map.of());
      CompletableFuture<InflationSnapshot> inflationFuture =
          CompletableFuture.supplyAsync(this::fetchInflation, executor);
      CompletableFuture<NavigableMap<LocalDate, BigDecimal>> nbpFuture = needNbpRates
          ? CompletableFuture.supplyAsync(this::fetchNbpReferenceRates, executor)
          : CompletableFuture.completedFuture(new TreeMap<>());

      return new MarketDataBatch(
          AsyncFutureUtils.joinUnwrapping(quotesFuture),
          AsyncFutureUtils.joinUnwrapping(historyFuture),
          AsyncFutureUtils.joinUnwrapping(inflationFuture),
          AsyncFutureUtils.joinUnwrapping(nbpFuture),
          historyUnavailable.get(),
          historyEnd);
    }
  }

  private Map<String, FxSeries> fetchFxSeries(
      MarketRequirements requirements,
      Map<UUID, Instrument> instruments,
      MarketDataBatch marketData,
      String baseCurrency,
      LocalDate requestedHistoryStart,
      Set<Currency> extraTargetCurrencies) {
    Set<CurrencyPair> corePairs = new LinkedHashSet<>();
    Set<CurrencyPair> optionalPairs = new LinkedHashSet<>();
    addInstrumentPairs(corePairs, requirements.fxInstrumentIds(), instruments, baseCurrency);
    addInstrumentPairs(optionalPairs, requirements.soldInstrumentIds(), instruments, baseCurrency);
    Set<String> soldQuoteKeys = requirements.soldInstrumentIds().stream()
        .map(id -> MarketSnapshot.quoteKey(instruments.get(id), id))
        .collect(Collectors.toSet());
    for (Map.Entry<String, MarketQuote> entry : marketData.quotes().entrySet()) {
      MarketQuote quote = entry.getValue();
      if (quote != null && !quote.unavailable()) {
        addPairIfDifferent(
            soldQuoteKeys.contains(entry.getKey()) ? optionalPairs : corePairs,
            quote.currency(),
            baseCurrency);
      }
    }
    for (PriceHistory history : marketData.histories().values()) {
      if (history != null) {
        addPairIfDifferent(corePairs, history.currency(), baseCurrency);
      }
    }

    if (extraTargetCurrencies != null && !extraTargetCurrencies.isEmpty()) {
      for (Currency targetCurrency : extraTargetCurrencies) {
        if (targetCurrency != null) {
          addPairIfDifferent(optionalPairs, baseCurrency, targetCurrency.name());
        }
      }
    }
    optionalPairs.removeAll(corePairs);

    if (corePairs.isEmpty() && optionalPairs.isEmpty()) {
      return Map.of();
    }

    LocalDate historyEnd = marketData.effectiveHistoryEnd();
    LocalDate fxStart = requirements.fxHistoryStart(requestedHistoryStart);
    if (fxStart.isAfter(historyEnd)) {
      fxStart = historyEnd;
    }

    Map<String, FxSeries> combined = new LinkedHashMap<>();
    if (!corePairs.isEmpty()) {
      Map<String, FxSeries> coreSeries =
          currencyDataPort.getBatchFxHistory(corePairs, fxStart, historyEnd);
      if (coreSeries != null) {
        combined.putAll(coreSeries);
      }
    }

    if (!optionalPairs.isEmpty()) {
      try {
        Map<String, FxSeries> optionalSeries =
            currencyDataPort.getBatchFxHistory(optionalPairs, fxStart, historyEnd);
        if (optionalSeries != null) {
          combined.putAll(optionalSeries);
        }
      } catch (MarketDataUnavailableException exception) {
        log.warn(
            "Optional FX history batch unavailable, falling back per pair: {}",
            exception.getMessage());
        if (optionalPairs.size() > 1) {
          for (CurrencyPair pair : optionalPairs) {
            try {
              Map<String, FxSeries> single =
                  currencyDataPort.getBatchFxHistory(Set.of(pair), fxStart, historyEnd);
              if (single != null) {
                combined.putAll(single);
              }
            } catch (MarketDataUnavailableException perPairEx) {
              log.warn(
                  "FX history unavailable for optional pair {}:{}: {}",
                  pair.from(),
                  pair.to(),
                  perPairEx.getMessage());
            }
          }
        }
      }
    }

    return combined;
  }

  private Map<String, MarketQuote> fetchQuotes(Set<String> quoteKeys) {
    try {
      return priceDataPort.getBatchQuotes(quoteKeys);
    } catch (MarketDataUnavailableException exception) {
      log.warn("Quote batch unavailable, degrading positions to unavailable: {}", exception.getMessage());
      return Map.of();
    }
  }

  private Map<String, PriceHistory> fetchHistory(
      Set<String> quoteKeys, LocalDate startDate, AtomicBoolean unavailableFlag) {
    try {
      return priceDataPort.getBatchHistory(quoteKeys, startDate);
    } catch (MarketDataUnavailableException exception) {
      log.warn("Price history batch unavailable, degrading historical valuation: {}", exception.getMessage());
      unavailableFlag.set(true);
      return Map.of();
    }
  }

  private InflationSnapshot fetchInflation() {
    try {
      return marketAnalyticsPort.getInflation();
    } catch (MarketDataUnavailableException exception) {
      log.warn("Inflation data unavailable, degrading CPI-dependent metrics: {}", exception.getMessage());
      return new InflationSnapshot(null, Map.of());
    }
  }

  private NavigableMap<LocalDate, BigDecimal> fetchNbpReferenceRates() {
    try {
      NavigableMap<LocalDate, BigDecimal> rates = currencyDataPort.getNbpReferenceRates();
      return rates != null ? rates : new TreeMap<>();
    } catch (MarketDataUnavailableException exception) {
      log.warn("NBP reference rates unavailable, degrading ROR/DOR valuation: {}", exception.getMessage());
      return new TreeMap<>();
    }
  }

  private static void addInstrumentPairs(
      Set<CurrencyPair> pairs,
      Set<UUID> instrumentIds,
      Map<UUID, Instrument> instruments,
      String baseCurrency) {
    for (UUID instrumentId : instrumentIds) {
      Instrument instrument = instruments.get(instrumentId);
      if (instrument != null && instrument.getCurrency() != null) {
        addPairIfDifferent(pairs, instrument.getCurrency().name(), baseCurrency);
      }
    }
  }

  private static void addPairIfDifferent(Set<CurrencyPair> pairs, String rawFrom, String baseCurrency) {
    String normalized = Currency.normalizeCode(rawFrom, null);
    if (normalized != null && !normalized.equalsIgnoreCase(baseCurrency)) {
      pairs.add(new CurrencyPair(normalized, baseCurrency));
    }
  }
}
