package pl.investassist.social.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.repository.PortfolioRepository;
import pl.investassist.portfolio.service.PortfolioAnalyticsService;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.entity.LeaderboardSnapshot;
import pl.investassist.social.enums.LeaderboardStatus;
import pl.investassist.social.repository.FriendshipRepository;
import pl.investassist.social.repository.LeaderboardSnapshotRepository;

@Service
public class LeaderboardSnapshotService {

  private static final Logger log = LoggerFactory.getLogger(LeaderboardSnapshotService.class);

  private final LeaderboardSnapshotRepository snapshotRepository;
  private final PortfolioRepository portfolioRepository;
  private final UserRepository userRepository;
  private final FriendshipRepository friendshipRepository;
  private final PortfolioAnalyticsService analyticsService;
  private final Clock clock;
  private final TransactionTemplate readOnlyTxTemplate;
  private final TransactionTemplate requiresNewTxTemplate;

  @Autowired
  public LeaderboardSnapshotService(
      LeaderboardSnapshotRepository snapshotRepository,
      PortfolioRepository portfolioRepository,
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      PortfolioAnalyticsService analyticsService,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.snapshotRepository = snapshotRepository;
    this.portfolioRepository = portfolioRepository;
    this.userRepository = userRepository;
    this.friendshipRepository = friendshipRepository;
    this.analyticsService = analyticsService;
    this.clock = clock;
    if (transactionManager != null) {
      TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
      readOnly.setReadOnly(true);
      this.readOnlyTxTemplate = readOnly;

      TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
      requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      this.requiresNewTxTemplate = requiresNew;
    } else {
      this.readOnlyTxTemplate = null;
      this.requiresNewTxTemplate = null;
    }
  }

  public LeaderboardSnapshotService(
      LeaderboardSnapshotRepository snapshotRepository,
      PortfolioRepository portfolioRepository,
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      PortfolioAnalyticsService analyticsService,
      Clock clock) {
    this(
        snapshotRepository,
        portfolioRepository,
        userRepository,
        friendshipRepository,
        analyticsService,
        clock,
        null);
  }

  public void refreshPortfolio(UUID portfolioId, Set<Currency> targetCurrencies) {
    if (portfolioId == null || targetCurrencies == null || targetCurrencies.isEmpty()) {
      return;
    }
    Portfolio portfolio =
        executeReadOnly(() -> portfolioRepository.findById(portfolioId).orElse(null));
    if (portfolio == null) {
      return;
    }

    Map<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> metrics =
        analyticsService.computeLeaderboardMetrics(portfolio, targetCurrencies);
    if (metrics.isEmpty()) {
      return;
    }

    LocalDate today = LocalDate.now(clock);
    LocalDateTime computedAt = LocalDateTime.now(clock);
    List<LeaderboardSnapshot> toSave = new ArrayList<>();

    for (Map.Entry<Currency, Map<Timeframe, LeaderboardPortfolioMetric>> currencyEntry :
        metrics.entrySet()) {
      Currency currency = currencyEntry.getKey();
      for (Map.Entry<Timeframe, LeaderboardPortfolioMetric> tfEntry :
          currencyEntry.getValue().entrySet()) {
        Timeframe timeframe = tfEntry.getKey();
        LeaderboardPortfolioMetric metric = tfEntry.getValue();

        LeaderboardSnapshot snapshot = new LeaderboardSnapshot();
        snapshot.setPortfolioId(portfolioId);
        snapshot.setTargetCurrency(currency);
        snapshot.setTimeframe(timeframe);
        snapshot.setSnapshotDate(today);
        snapshot.setTwrPct(metric.twrPct());
        snapshot.setPortfolioStartDate(metric.portfolioStartDate());
        snapshot.setPartialPeriod(metric.partialPeriod());
        snapshot.setStatus(mapStatus(metric.status()));
        snapshot.setComputedAt(computedAt);
        toSave.add(snapshot);
      }
    }

    if (!toSave.isEmpty()) {
      executeRequiresNew(() -> snapshotRepository.saveAll(toSave));
    }
  }

  public void ensureSnapshots(UUID portfolioId, Currency targetCurrency) {
    if (portfolioId == null || targetCurrency == null) {
      return;
    }
    LocalDate today = LocalDate.now(clock);
    List<LeaderboardSnapshot> existing =
        executeReadOnly(
            () ->
                snapshotRepository.findAllByPortfolioIdAndTargetCurrency(
                    portfolioId, targetCurrency));
    Set<Timeframe> freshTimeframes = EnumSet.noneOf(Timeframe.class);
    for (LeaderboardSnapshot snapshot : existing) {
      if (snapshot.getTimeframe() != null
          && snapshot.getSnapshotDate() != null
          && !snapshot.getSnapshotDate().isBefore(today)) {
        freshTimeframes.add(snapshot.getTimeframe());
      }
    }
    if (freshTimeframes.size() == Timeframe.values().length) {
      return;
    }
    refreshPortfolio(portfolioId, Set.of(targetCurrency));
  }

  public void refreshAllActivePortfolios() {
    List<User> optedInUsers =
        executeReadOnly(userRepository::findAllByLeaderboardPortfolioIdIsNotNull);
    for (User user : optedInUsers) {
      UUID portfolioId = user.getLeaderboardPortfolioId();
      if (portfolioId == null) {
        continue;
      }
      try {
        Set<Currency> targetCurrencies =
            executeReadOnly(
                () -> {
                  List<User> friends =
                      SocialUsers.acceptedFriendsOf(
                          user.getId(), friendshipRepository, userRepository);
                  return SocialUsers.targetCurrenciesFor(user, friends);
                });
        refreshPortfolio(portfolioId, targetCurrencies);
      } catch (Exception ex) {
        log.warn(
            "Failed refreshing leaderboard snapshots for user={} portfolio={}: {}",
            user.getId(),
            portfolioId,
            ex.getMessage());
      }
    }
  }

  private <T> T executeReadOnly(Supplier<T> action) {
    if (readOnlyTxTemplate == null) {
      return action.get();
    }
    return readOnlyTxTemplate.execute(status -> action.get());
  }

  private void executeRequiresNew(Runnable action) {
    if (requiresNewTxTemplate == null) {
      action.run();
      return;
    }
    requiresNewTxTemplate.executeWithoutResult(status -> action.run());
  }

  private static LeaderboardStatus mapStatus(LeaderboardPortfolioMetric.Status status) {
    return switch (status) {
      case RANKED -> LeaderboardStatus.RANKED;
      case EMPTY -> LeaderboardStatus.EMPTY;
      case DEGRADED -> LeaderboardStatus.DEGRADED;
    };
  }
}
