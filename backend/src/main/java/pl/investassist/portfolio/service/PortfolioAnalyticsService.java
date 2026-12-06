package pl.investassist.portfolio.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.common.enums.Currency;
import pl.investassist.config.CacheConfig;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.portfolio.dto.response.AnnualReportResponse;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric;
import pl.investassist.portfolio.dto.response.PortfolioTimelineResponse;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.repository.TransactionRepository;
import pl.investassist.portfolio.valuation.AnnualReportEngine;
import pl.investassist.portfolio.valuation.LeaderboardEngine;
import pl.investassist.portfolio.valuation.MarketSnapshot;
import pl.investassist.portfolio.valuation.TaxMode;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.portfolio.valuation.TimelineEngine;
import pl.investassist.portfolio.valuation.ValuationEngine;
import pl.investassist.portfolio.valuation.ValuationInput;

@Service
public class PortfolioAnalyticsService {

  private final TransactionRepository transactionRepository;
  private final InstrumentRepository instrumentRepository;
  private final MarketSnapshotLoader marketContextLoader;
  private final Clock clock;
  private final TransactionTemplate readOnlyTxTemplate;

  public PortfolioAnalyticsService(
      TransactionRepository transactionRepository,
      InstrumentRepository instrumentRepository,
      MarketSnapshotLoader marketContextLoader,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.transactionRepository = transactionRepository;
    this.instrumentRepository = instrumentRepository;
    this.marketContextLoader = marketContextLoader;
    this.clock = clock;
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    this.readOnlyTxTemplate = template;
  }

  public record ProjectionBasis(
      PortfolioValuationResponse valuation,
      ValuationEngine.ProjectionSeed seed,
      LocalDateTime firstTransactionAt) {}

  private record StoredPortfolio(List<Transaction> transactions, Map<UUID, Instrument> instruments) {}

  @Cacheable(
      value = CacheConfig.CACHE_PORTFOLIO_VALUATION,
      condition = "@portfolioCacheService.isCacheEnabled(#portfolio.id)",
      unless = "#result == null || #result.isDegraded()",
      key = "#portfolio.id + ':v' + @portfolioCacheService.versionOf(#portfolio.id) + ':' + #taxMode")
  public PortfolioValuationResponse getValuation(Portfolio portfolio, TaxMode taxMode) {
    StoredPortfolio stored = loadPortfolioSnapshot(portfolio.getId());
    return ValuationEngine.evaluate(
        valuationInput(portfolio, stored, taxMode, new MarketSnapshotLoader.Scope.Valuation()));
  }

  public ProjectionBasis getProjectionBasis(Portfolio portfolio, TaxMode taxMode) {
    StoredPortfolio snapshot = loadPortfolioSnapshot(portfolio.getId());
    ValuationInput input = valuationInput(
        portfolio, snapshot, taxMode, new MarketSnapshotLoader.Scope.Valuation());
    LocalDateTime firstTransactionAt = snapshot.transactions().stream()
        .map(Transaction::getExecutedAt)
        .min(LocalDateTime::compareTo)
        .orElse(null);
    ValuationEngine.ValuationWithSeed result = ValuationEngine.evaluateWithSeed(input);
    return new ProjectionBasis(result.valuation(), result.seed(), firstTransactionAt);
  }

  private ValuationInput valuationInput(
      Portfolio portfolio, StoredPortfolio stored, TaxMode taxMode, MarketSnapshotLoader.Scope scope) {
    LocalDateTime now = LocalDateTime.now(clock);
    if (stored.transactions().isEmpty() || scope.isBeyond(now.toLocalDate())) {
      return new ValuationInput(portfolio, stored.transactions(), MarketSnapshot.empty(now), taxMode);
    }
    MarketSnapshot market =
        marketContextLoader.load(portfolio, stored.transactions(), stored.instruments(), scope, now);
    return new ValuationInput(portfolio, stored.transactions(), market, taxMode);
  }

  @Cacheable(
      value = CacheConfig.CACHE_PORTFOLIO_TIMELINE,
      condition = "@portfolioCacheService.isCacheEnabled(#portfolio.id)",
      unless = "#result == null || #result.degraded()",
      key = "#portfolio.id + ':v' + @portfolioCacheService.versionOf(#portfolio.id) + ':' + #timeframe + ':' + #taxMode")
  public PortfolioTimelineResponse getTimeline(Portfolio portfolio, Timeframe timeframe, TaxMode taxMode) {
    Timeframe resolvedTimeframe = timeframe;
    StoredPortfolio stored = loadPortfolioSnapshot(portfolio.getId());
    ValuationInput input = valuationInput(
        portfolio,
        stored,
        taxMode,
        new MarketSnapshotLoader.Scope.Timeline(resolvedTimeframe));
    return TimelineEngine.build(input, resolvedTimeframe);
  }

  @Cacheable(
      value = CacheConfig.CACHE_PORTFOLIO_REPORT,
      condition = "@portfolioCacheService.isCacheEnabled(#portfolio.id)",
      unless = "#result == null || #result.degraded()",
      key = "#portfolio.id + ':v' + @portfolioCacheService.versionOf(#portfolio.id) + ':' + #year + ':' + #taxMode")
  public AnnualReportResponse getAnnualReport(Portfolio portfolio, int year, TaxMode taxMode) {
    StoredPortfolio stored = loadPortfolioSnapshot(portfolio.getId());
    ValuationInput input = valuationInput(
        portfolio, stored, taxMode, new MarketSnapshotLoader.Scope.AnnualReport(year));
    return AnnualReportEngine.build(input, year);
  }

  public Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> computeLeaderboardMetrics(
      Portfolio portfolio, Set<Currency> targetCurrencies) {
    if (targetCurrencies == null || targetCurrencies.isEmpty()) {
      return Map.of();
    }
    StoredPortfolio stored = loadPortfolioSnapshot(portfolio.getId());
    LocalDateTime now = LocalDateTime.now(clock);
    if (stored.transactions().isEmpty()) {
      return LeaderboardEngine.compute(
          new ValuationInput(portfolio, stored.transactions(), MarketSnapshot.empty(now), TaxMode.NETTO),
          targetCurrencies);
    }
    MarketSnapshot market;
    try {
      market =
          marketContextLoader.load(
              portfolio,
              stored.transactions(),
              stored.instruments(),
              new MarketSnapshotLoader.Scope.Timeline(Timeframe.MAX),
              now,
              targetCurrencies);
    } catch (MarketDataUnavailableException ex) {
      market =
          new MarketSnapshot(
              stored.instruments(), Map.of(), Map.of(), Map.of(), null, null, now, true);
    }
    return LeaderboardEngine.compute(
        new ValuationInput(portfolio, stored.transactions(), market, TaxMode.NETTO),
        targetCurrencies);
  }

  private StoredPortfolio loadPortfolioSnapshot(UUID portfolioId) {
    return readOnlyTxTemplate.execute(status -> {
      List<Transaction> transactions = transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolioId);
      Set<UUID> instrumentIds = transactions.stream()
          .map(Transaction::getInstrumentId)
          .filter(Objects::nonNull)
          .collect(Collectors.toCollection(LinkedHashSet::new));
      Map<UUID, Instrument> instruments = new HashMap<>();
      if (!instrumentIds.isEmpty()) {
        instrumentRepository.findAllById(instrumentIds)
            .forEach(instrument -> instruments.put(instrument.getId(), instrument));
      }
      return new StoredPortfolio(transactions, instruments);
    });
  }
}
