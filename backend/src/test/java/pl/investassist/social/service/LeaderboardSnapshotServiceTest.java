package pl.investassist.social.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.RecordingTransactionManager;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric;
import pl.investassist.portfolio.dto.response.LeaderboardPortfolioMetric.Status;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.repository.PortfolioRepository;
import pl.investassist.portfolio.service.PortfolioAnalyticsService;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.entity.LeaderboardSnapshot;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.enums.LeaderboardStatus;
import pl.investassist.social.repository.FriendshipRepository;
import pl.investassist.social.repository.LeaderboardSnapshotRepository;

class LeaderboardSnapshotServiceTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-04-15T01:00:00Z"), ZoneOffset.UTC);

  private LeaderboardSnapshotRepository snapshotRepository;
  private PortfolioRepository portfolioRepository;
  private UserRepository userRepository;
  private FriendshipRepository friendshipRepository;
  private PortfolioAnalyticsService analyticsService;
  private LeaderboardSnapshotService snapshotService;

  @BeforeEach
  void setUp() {
    snapshotRepository = mock(LeaderboardSnapshotRepository.class);
    portfolioRepository = mock(PortfolioRepository.class);
    userRepository = mock(UserRepository.class);
    friendshipRepository = mock(FriendshipRepository.class);
    analyticsService = mock(PortfolioAnalyticsService.class);
    snapshotService =
        new LeaderboardSnapshotService(
            snapshotRepository,
            portfolioRepository,
            userRepository,
            friendshipRepository,
            analyticsService,
            FIXED_CLOCK);
  }

  @Test
  void refreshPortfolio_persistsSnapshotsAcrossAllTimeframesAndCurrencies() {
    Portfolio portfolio = portfolio(UUID.randomUUID(), Currency.PLN);
    when(portfolioRepository.findById(portfolio.getId())).thenReturn(Optional.of(portfolio));
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrencyIn(
            eq(portfolio.getId()), anyCollection()))
        .thenReturn(List.of());

    Map<Timeframe, LeaderboardPortfolioMetric> plnMetrics = allTimeframes(new BigDecimal("14.25"));
    when(analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN)))
        .thenReturn(Map.of(Currency.PLN, plnMetrics));

    snapshotService.refreshPortfolio(portfolio.getId(), Set.of(Currency.PLN));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<LeaderboardSnapshot>> captor = ArgumentCaptor.forClass(List.class);
    verify(snapshotRepository).saveAll(captor.capture());

    List<LeaderboardSnapshot> saved = captor.getValue();
    assertThat(saved).hasSize(Timeframe.values().length);
    assertThat(saved)
        .allSatisfy(
            snap -> {
              assertThat(snap.getPortfolioId()).isEqualTo(portfolio.getId());
              assertThat(snap.getTargetCurrency()).isEqualTo(Currency.PLN);
              assertThat(snap.getSnapshotDate()).isEqualTo(TODAY);
              assertThat(snap.getTwrPct()).isEqualByComparingTo("14.25");
              assertThat(snap.getStatus()).isEqualTo(LeaderboardStatus.RANKED);
            });
  }

  @Test
  void ensureSnapshots_skipsComputationWhenCurrentSnapshotAlreadyExists() {
    UUID portfolioId = UUID.randomUUID();
    List<LeaderboardSnapshot> existing =
        java.util.Arrays.stream(Timeframe.values())
            .map(tf -> snapshot(portfolioId, Currency.USD, tf, TODAY))
            .toList();
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrency(portfolioId, Currency.USD))
        .thenReturn(existing);

    snapshotService.ensureSnapshots(portfolioId, Currency.USD);

    verify(analyticsService, never()).computeLeaderboardMetrics(any(), any());
    verify(snapshotRepository, never()).saveAll(any());
  }

  @Test
  void refreshAllActivePortfolios_isolatesFailingPortfolioSoOthersContinue() {
    User u1 = user(Currency.PLN);
    User u2 = user(Currency.EUR);
    Portfolio p1 = portfolio(u1.getId(), Currency.PLN);
    Portfolio p2 = portfolio(u2.getId(), Currency.EUR);
    u1.setLeaderboardPortfolioId(p1.getId());
    u2.setLeaderboardPortfolioId(p2.getId());

    Friendship f12 = new Friendship();
    f12.setId(UUID.randomUUID());
    f12.setRequesterId(u1.getId());
    f12.setAddresseeId(u2.getId());
    f12.setStatus(FriendshipStatus.ACCEPTED);

    when(userRepository.findAllByLeaderboardPortfolioIdIsNotNull()).thenReturn(List.of(u1, u2));
    when(friendshipRepository.findAllAcceptedForUser(u1.getId())).thenReturn(List.of(f12));
    when(friendshipRepository.findAllAcceptedForUser(u2.getId())).thenReturn(List.of(f12));
    when(userRepository.findAllById(anyCollection())).thenReturn(List.of(u1, u2));
    when(portfolioRepository.findById(p1.getId())).thenReturn(Optional.of(p1));
    when(portfolioRepository.findById(p2.getId())).thenReturn(Optional.of(p2));
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrencyIn(any(), anyCollection()))
        .thenReturn(List.of());

    when(analyticsService.computeLeaderboardMetrics(eq(p1), any()))
        .thenThrow(new RuntimeException("boom"));
    when(analyticsService.computeLeaderboardMetrics(eq(p2), any()))
        .thenReturn(
            Map.of(
                Currency.EUR, allTimeframes(new BigDecimal("5.00")),
                Currency.PLN, allTimeframes(new BigDecimal("6.50"))));

    snapshotService.refreshAllActivePortfolios();

    verify(analyticsService).computeLeaderboardMetrics(eq(p2), eq(Set.of(Currency.EUR, Currency.PLN)));
    verify(snapshotRepository).saveAll(any());
  }

  @Test
  void ensureSnapshots_refreshesWhenSnapshotsAreMissing() {
    Portfolio portfolio = portfolio(UUID.randomUUID(), Currency.USD);
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrency(portfolio.getId(), Currency.USD))
        .thenReturn(List.of());
    when(portfolioRepository.findById(portfolio.getId())).thenReturn(Optional.of(portfolio));
    when(analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.USD)))
        .thenReturn(Map.of(Currency.USD, allTimeframes(new BigDecimal("7.50"))));

    snapshotService.ensureSnapshots(portfolio.getId(), Currency.USD);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<LeaderboardSnapshot>> captor = ArgumentCaptor.forClass(List.class);
    verify(snapshotRepository).saveAll(captor.capture());
    assertThat(captor.getValue()).hasSize(Timeframe.values().length);
    assertThat(captor.getValue())
        .allSatisfy(
            snap -> {
              assertThat(snap.getSnapshotDate()).isEqualTo(TODAY);
              assertThat(snap.getTwrPct()).isEqualByComparingTo("7.50");
            });
  }

  @Test
  void ensureSnapshots_refreshesWhenExistingSnapshotsAreStale() {
    Portfolio portfolio = portfolio(UUID.randomUUID(), Currency.PLN);
    List<LeaderboardSnapshot> stale =
        java.util.Arrays.stream(Timeframe.values())
            .map(tf -> snapshot(portfolio.getId(), Currency.PLN, tf, TODAY.minusDays(1)))
            .toList();
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrency(portfolio.getId(), Currency.PLN))
        .thenReturn(stale);
    when(portfolioRepository.findById(portfolio.getId())).thenReturn(Optional.of(portfolio));
    when(analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN)))
        .thenReturn(Map.of(Currency.PLN, allTimeframes(new BigDecimal("18.40"))));

    snapshotService.ensureSnapshots(portfolio.getId(), Currency.PLN);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<LeaderboardSnapshot>> captor = ArgumentCaptor.forClass(List.class);
    verify(snapshotRepository).saveAll(captor.capture());
    assertThat(captor.getValue()).hasSize(Timeframe.values().length);
    assertThat(captor.getValue())
        .allSatisfy(
            snap -> {
              assertThat(snap.getSnapshotDate()).isEqualTo(TODAY);
              assertThat(snap.getTwrPct()).isEqualByComparingTo("18.40");
              assertThat(snap.getComputedAt()).isEqualTo(LocalDateTime.of(2026, 4, 15, 1, 0));
            });
  }

  @Test
  void ensureSnapshots_refreshesWhenTimeframeCoverageIsIncomplete() {
    Portfolio portfolio = portfolio(UUID.randomUUID(), Currency.EUR);
    when(snapshotRepository.findAllByPortfolioIdAndTargetCurrency(portfolio.getId(), Currency.EUR))
        .thenReturn(List.of(snapshot(portfolio.getId(), Currency.EUR, Timeframe.YTD, TODAY)));
    when(portfolioRepository.findById(portfolio.getId())).thenReturn(Optional.of(portfolio));
    when(analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.EUR)))
        .thenReturn(Map.of(Currency.EUR, allTimeframes(new BigDecimal("11.10"))));

    snapshotService.ensureSnapshots(portfolio.getId(), Currency.EUR);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<LeaderboardSnapshot>> captor = ArgumentCaptor.forClass(List.class);
    verify(snapshotRepository).saveAll(captor.capture());
    assertThat(captor.getValue()).hasSize(Timeframe.values().length);
    assertThat(captor.getValue())
        .extracting(LeaderboardSnapshot::getTimeframe)
        .containsExactlyInAnyOrder(Timeframe.values());
  }

  @Test
  void refreshPortfolio_computesOutsideTxAndPersistsInRequiresNewWithoutPoisoningCallerTx() {
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    LeaderboardSnapshotService txAwareService =
        new LeaderboardSnapshotService(
            snapshotRepository,
            portfolioRepository,
            userRepository,
            friendshipRepository,
            analyticsService,
            FIXED_CLOCK,
            txManager);

    Portfolio portfolio = portfolio(UUID.randomUUID(), Currency.PLN);
    AtomicBoolean readOnlyActive = new AtomicBoolean(false);
    AtomicBoolean txActiveDuringCompute = new AtomicBoolean(true);
    AtomicBoolean saveInWritableTx = new AtomicBoolean(false);

    when(portfolioRepository.findById(portfolio.getId()))
        .thenAnswer(
            inv -> {
              readOnlyActive.set(
                  TransactionSynchronizationManager.isActualTransactionActive()
                      && TransactionSynchronizationManager.isCurrentTransactionReadOnly());
              return Optional.of(portfolio);
            });
    when(analyticsService.computeLeaderboardMetrics(portfolio, Set.of(Currency.PLN)))
        .thenAnswer(
            inv -> {
              txActiveDuringCompute.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return Map.of(Currency.PLN, allTimeframes(new BigDecimal("9.25")));
            });
    when(snapshotRepository.saveAll(any()))
        .thenAnswer(
            inv -> {
              saveInWritableTx.set(
                  TransactionSynchronizationManager.isActualTransactionActive()
                      && !TransactionSynchronizationManager.isCurrentTransactionReadOnly());
              return inv.getArgument(0);
            });

    txAwareService.refreshPortfolio(portfolio.getId(), Set.of(Currency.PLN));

    assertThat(readOnlyActive.get()).isTrue();
    assertThat(txActiveDuringCompute.get()).isFalse();
    assertThat(saveInWritableTx.get()).isTrue();
    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRED, true, "COMMIT"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "COMMIT"));

    txManager.events.clear();
    when(snapshotRepository.saveAll(any()))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));

    TransactionTemplate outerTx = new TransactionTemplate(txManager);
    outerTx.executeWithoutResult(
        status -> {
          try {
            txAwareService.refreshPortfolio(portfolio.getId(), Set.of(Currency.PLN));
          } catch (RuntimeException ignored) {
          }
        });

    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRED, false, "COMMIT"));
  }

  @Test
  void refreshAllActivePortfolios_selfInvocationRunsSaveAllInRequiresNewPerPortfolio() {
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    LeaderboardSnapshotService txAwareService =
        new LeaderboardSnapshotService(
            snapshotRepository,
            portfolioRepository,
            userRepository,
            friendshipRepository,
            analyticsService,
            FIXED_CLOCK,
            txManager);

    User u1 = user(Currency.PLN);
    User u2 = user(Currency.EUR);
    Portfolio p1 = portfolio(u1.getId(), Currency.PLN);
    Portfolio p2 = portfolio(u2.getId(), Currency.EUR);
    u1.setLeaderboardPortfolioId(p1.getId());
    u2.setLeaderboardPortfolioId(p2.getId());

    when(userRepository.findAllByLeaderboardPortfolioIdIsNotNull()).thenReturn(List.of(u1, u2));
    when(friendshipRepository.findAllAcceptedForUser(any())).thenReturn(List.of());
    when(portfolioRepository.findById(p1.getId())).thenReturn(Optional.of(p1));
    when(portfolioRepository.findById(p2.getId())).thenReturn(Optional.of(p2));
    when(analyticsService.computeLeaderboardMetrics(eq(p1), any()))
        .thenReturn(Map.of(Currency.PLN, allTimeframes(new BigDecimal("4.00"))));
    when(analyticsService.computeLeaderboardMetrics(eq(p2), any()))
        .thenReturn(Map.of(Currency.EUR, allTimeframes(new BigDecimal("6.00"))));
    when(snapshotRepository.saveAll(any()))
        .thenThrow(new DataIntegrityViolationException("p1 save failed"))
        .thenAnswer(inv -> inv.getArgument(0));

    txAwareService.refreshAllActivePortfolios();

    assertThat(txManager.events)
        .containsSubsequence(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "ROLLBACK"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW, false, "COMMIT"));
  }

  private static Map<Timeframe, LeaderboardPortfolioMetric> allTimeframes(BigDecimal twr) {
    Map<Timeframe, LeaderboardPortfolioMetric> map = new EnumMap<>(Timeframe.class);
    for (Timeframe tf : Timeframe.values()) {
      map.put(
          tf,
          new LeaderboardPortfolioMetric(
              twr, LocalDate.of(2026, 1, 10), tf == Timeframe.YTD, Status.RANKED));
    }
    return map;
  }

  private static User user(Currency baseCurrency) {
    User u = new User("u@example.com", "h", "First", "Last", Role.USER, baseCurrency);
    u.setId(UUID.randomUUID());
    return u;
  }

  private static Portfolio portfolio(UUID userId, Currency baseCurrency) {
    Portfolio p = new Portfolio();
    p.setId(UUID.randomUUID());
    p.setUserId(userId);
    p.setName("Main");
    p.setBaseCurrency(baseCurrency);
    return p;
  }

  private static LeaderboardSnapshot snapshot(
      UUID portfolioId, Currency currency, Timeframe timeframe, LocalDate date) {
    LeaderboardSnapshot s = new LeaderboardSnapshot();
    s.setPortfolioId(portfolioId);
    s.setTargetCurrency(currency);
    s.setTimeframe(timeframe);
    s.setSnapshotDate(date);
    s.setTwrPct(new BigDecimal("10.00"));
    s.setPortfolioStartDate(LocalDate.of(2026, 1, 10));
    s.setPartialPeriod(false);
    s.setStatus(LeaderboardStatus.RANKED);
    return s;
  }
}
