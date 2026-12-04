package pl.investassist.portfolio.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import pl.investassist.config.CacheConfig;
import pl.investassist.marketdata.EquityHoldingsCapper;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.dto.ProjectionResponse;
import pl.investassist.marketdata.dto.ProjectionResponse.EtfStatsDto;
import pl.investassist.marketdata.dto.ProjectionResponse.ProjectionInputsDto;
import pl.investassist.marketdata.model.MonteCarloBondSeed;
import pl.investassist.marketdata.model.MonteCarloEquityHolding;
import pl.investassist.marketdata.model.MonteCarloRequest;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.portfolio.dto.request.ProjectionRequest;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.service.PortfolioAnalyticsService.ProjectionBasis;
import pl.investassist.portfolio.valuation.Rounding;
import pl.investassist.portfolio.valuation.TaxMode;
import pl.investassist.portfolio.valuation.TaxPolicy;
import pl.investassist.portfolio.valuation.ValuationEngine;

@Service
public class PortfolioProjectionService {

  private static final Logger log = LoggerFactory.getLogger(PortfolioProjectionService.class);
  private static final int DETERMINISTIC_SEED = 42;
  private static final double MILLIS_PER_AVG_MONTH = 86_400_000.0 * 30.4375;

  private final PortfolioAnalyticsService portfolioAnalyticsService;
  private final MarketAnalyticsPort marketAnalyticsPort;
  private final Clock clock;

  public PortfolioProjectionService(
      PortfolioAnalyticsService portfolioAnalyticsService,
      MarketAnalyticsPort marketAnalyticsPort,
      Clock clock) {
    this.portfolioAnalyticsService = portfolioAnalyticsService;
    this.marketAnalyticsPort = marketAnalyticsPort;
    this.clock = clock;
  }

  @Cacheable(
      value = CacheConfig.CACHE_PORTFOLIO_PROJECTION,
      condition = "@portfolioCacheService.isCacheEnabled(#portfolio.id)",
      unless = "#result == null || #result.degraded()",
      key = "#portfolio.id + ':v' + @portfolioCacheService.versionOf(#portfolio.id) + ':' + #request.cacheKeySuffix()")
  public ProjectionResponse getProjection(Portfolio portfolio, ProjectionRequest request) {
    TaxMode resolvedTaxMode = request.effectiveTaxMode();
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDate today = now.toLocalDate();
    ProjectionBasis basis = portfolioAnalyticsService.getProjectionBasis(portfolio, resolvedTaxMode);
    PortfolioValuationResponse valuation = basis.valuation();
    ValuationEngine.ProjectionSeed seed = basis.seed();

    EtfStatsDto etfStats = fetchEtfStats(seed, portfolio.getBaseCurrency().name());
    BigDecimal monthlyDca = request.monthlyDca() != null
        ? request.monthlyDca()
        : defaultMonthlyDca(seed.startInvestedCapital(), basis.firstTransactionAt(), now);
    double dcaEquityShare = request.dcaEquityShare() != null
        ? request.dcaEquityShare()
        : defaultDcaEquityShare(seed);

    MonteCarloRequest monteCarloRequest = new MonteCarloRequest(
        request.effectiveHorizonYears(),
        today.toString(),
        toEquityHoldings(seed),
        buildBondSeed(seed),
        seed.startInvestedCapital(),
        monthlyDca,
        dcaEquityShare,
        resolvedTaxMode.name(),
        TaxPolicy.BELKA_RATE,
        request.effectiveRealMode(),
        request.effectiveBondRollover(),
        seed.currentCpiPct(),
        request.targetGoal(),
        request.etfReturnOverridePct(),
        DETERMINISTIC_SEED,
        portfolio.getBaseCurrency().name());

    MonteCarloRequest capped = EquityHoldingsCapper.cap(monteCarloRequest);
    ProjectionResponse projection = marketAnalyticsPort.runMonteCarlo(capped);
    if (projection == null) {
      return null;
    }
    if (capped != monteCarloRequest) {
      projection = withCappedWarning(projection, monteCarloRequest.equityHoldings().size());
    }
    BigDecimal etfReturnPct = request.etfReturnOverridePct() != null
        ? request.etfReturnOverridePct()
        : etfStats != null ? etfStats.returnPct() : null;
    projection = projection.withInputs(
        new ProjectionInputsDto(monthlyDca, dcaEquityShare, etfReturnPct), etfStats);
    boolean statsMissing = !seed.equityWeights().isEmpty() && etfStats == null;
    return valuation.isDegraded() || statsMissing ? projection.asDegraded() : projection;
  }

  private EtfStatsDto fetchEtfStats(ValuationEngine.ProjectionSeed seed, String baseCurrency) {
    if (seed.equityWeights().isEmpty()) {
      return null;
    }
    List<PortfolioStatsRequestDto.Holding> holdings = EquityHoldingsCapper.cap(
        seed.equityWeights().stream()
            .map(weight -> new PortfolioStatsRequestDto.Holding(
                weight.symbol(), BigDecimal.ZERO, weight.valueBase()))
            .toList());
    PortfolioStatsResponseDto stats;
    try {
      stats = marketAnalyticsPort.getPortfolioStats(new PortfolioStatsRequestDto(holdings, baseCurrency));
    } catch (RuntimeException e) {
      log.warn("Portfolio statistics unavailable for projection: {}", e.getMessage());
      return null;
    }
    if (stats == null) {
      return null;
    }
    return new EtfStatsDto(
        toPercent(stats.weightedReturn()),
        toPercent(stats.weightedTer()),
        toPercent(stats.weightedVolatility()));
  }

  private static BigDecimal toPercent(BigDecimal fraction) {
    return fraction != null ? fraction.multiply(Rounding.HUNDRED) : null;
  }

  static BigDecimal defaultMonthlyDca(
      BigDecimal totalInvested, LocalDateTime firstTransactionAt, LocalDateTime now) {
    if (firstTransactionAt == null || totalInvested.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    double elapsedMonths = Math.max(
        1.0, (double) Duration.between(firstTransactionAt, now).toMillis() / MILLIS_PER_AVG_MONTH);
    double averageMonthly = totalInvested.doubleValue() / elapsedMonths;
    return BigDecimal.valueOf(Math.max(0L, Math.round(averageMonthly / 100) * 100));
  }

  /** Equity share of new contributions mirrors the current portfolio mix; 50/50 when empty. */
  static double defaultDcaEquityShare(ValuationEngine.ProjectionSeed seed) {
    double bondShare = 0.5;
    if (seed.startTotalValue().signum() > 0) {
      double rawShare = seed.startBondValue().doubleValue() / seed.startTotalValue().doubleValue();
      double rounded = new BigDecimal(rawShare).setScale(2, RoundingMode.HALF_UP).doubleValue();
      bondShare = Math.min(1.0, Math.max(0.0, rounded));
    }
    return new BigDecimal(1 - bondShare).setScale(4, RoundingMode.HALF_UP).doubleValue();
  }

  private static List<MonteCarloEquityHolding> toEquityHoldings(ValuationEngine.ProjectionSeed seed) {
    return seed.equityWeights().stream()
        .map(weight -> new MonteCarloEquityHolding(
            weight.symbol(),
            weight.categoryCode(),
            weight.valueBase(),
            weight.weightPct().divide(Rounding.HUNDRED, 6, RoundingMode.HALF_UP)))
        .toList();
  }

  private static ProjectionResponse withCappedWarning(ProjectionResponse projection, int holdingCount) {
    List<String> warnings = new ArrayList<>();
    if (projection.proxyWarnings() != null) {
      warnings.addAll(projection.proxyWarnings());
    }
    warnings.add("Projection simulates the " + EquityHoldingsCapper.MAX_HOLDINGS + " largest of "
        + holdingCount + " holdings, scaled to the full equity value.");
    return projection.withProxyWarnings(warnings);
  }

  private static MonteCarloBondSeed buildBondSeed(ValuationEngine.ProjectionSeed seed) {
    ValuationEngine.BondComposition bonds = seed.bondComposition();
    return new MonteCarloBondSeed(
        bonds.fixedValue(),
        bonds.indexedValue(),
        seed.fixedBondYieldPct(),
        seed.indexedBondYieldPct(),
        bonds.averageRemainingMonths(),
        bonds.averageTermMonths());
  }
}
