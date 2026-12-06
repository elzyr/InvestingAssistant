package pl.investassist.social.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.RecordingTransactionManager;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.dto.LeaderboardEntryDto;
import pl.investassist.social.dto.LeaderboardResponse;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.entity.LeaderboardSnapshot;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.enums.LeaderboardStatus;
import pl.investassist.social.repository.FriendshipRepository;
import pl.investassist.social.repository.LeaderboardSnapshotRepository;

class LeaderboardQueryServiceTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-04-15T12:00:00Z"), ZoneOffset.UTC);

  private UserRepository userRepository;
  private FriendshipRepository friendshipRepository;
  private LeaderboardSnapshotRepository snapshotRepository;
  private LeaderboardSnapshotService snapshotService;
  private LeaderboardQueryService queryService;

  @BeforeEach
  void setUp() {
    userRepository = mock(UserRepository.class);
    friendshipRepository = mock(FriendshipRepository.class);
    snapshotRepository = mock(LeaderboardSnapshotRepository.class);
    snapshotService = mock(LeaderboardSnapshotService.class);
    queryService =
        new LeaderboardQueryService(
            userRepository,
            friendshipRepository,
            snapshotRepository,
            snapshotService,
            FIXED_CLOCK);
  }

  @Test
  void getLeaderboard_appliesCompetitionRankingTieBreakersAndBottomEmptyDegraded() {
    User viewer = user("viewer@ex.pl", "Viewer", "One", Currency.PLN, UUID.randomUUID());
    User earlierStart = user("e@ex.pl", "Zofia", "Alpha", Currency.EUR, UUID.randomUUID());
    User laterStart = user("l@ex.pl", "Adam", "Beta", Currency.PLN, UUID.randomUUID());
    User nameA = user("a@ex.pl", "Anna", "Nowak", Currency.PLN, UUID.randomUUID());
    User emptyFriend = user("em@ex.pl", "Empty", "User", Currency.PLN, UUID.randomUUID());
    User degradedFriend = user("dg@ex.pl", "Degraded", "User", Currency.PLN, UUID.randomUUID());

    when(userRepository.findById(viewer.getId())).thenReturn(Optional.of(viewer));
    when(friendshipRepository.findAllAcceptedForUser(viewer.getId()))
        .thenReturn(
            List.of(
                accepted(viewer.getId(), earlierStart.getId()),
                accepted(viewer.getId(), laterStart.getId()),
                accepted(viewer.getId(), nameA.getId()),
                accepted(viewer.getId(), emptyFriend.getId()),
                accepted(viewer.getId(), degradedFriend.getId())));
    when(userRepository.findAllById(anyCollection()))
        .thenReturn(List.of(earlierStart, laterStart, nameA, emptyFriend, degradedFriend));

    when(snapshotRepository.findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
            anyCollection(), eq(Currency.PLN), eq(Timeframe.YTD)))
        .thenReturn(
            List.of(
                ranked(laterStart.getLeaderboardPortfolioId(), "12.50", LocalDate.of(2026, 1, 10)),
                ranked(earlierStart.getLeaderboardPortfolioId(), "12.50", LocalDate.of(2025, 6, 1)),
                ranked(nameA.getLeaderboardPortfolioId(), "8.00", LocalDate.of(2026, 1, 5)),
                ranked(viewer.getLeaderboardPortfolioId(), "8.00", LocalDate.of(2026, 1, 5)),
                statusOnly(emptyFriend.getLeaderboardPortfolioId(), LeaderboardStatus.EMPTY),
                statusOnly(degradedFriend.getLeaderboardPortfolioId(), LeaderboardStatus.DEGRADED)));

    LeaderboardResponse response = queryService.getLeaderboard(viewer.getId(), Timeframe.YTD);

    assertThat(response.timeframe()).isEqualTo(Timeframe.YTD);
    assertThat(response.targetCurrency()).isEqualTo("PLN");
    assertThat(response.snapshotDate()).isEqualTo(TODAY);
    assertThat(response.mySelectedPortfolioId()).isEqualTo(viewer.getLeaderboardPortfolioId());

    List<LeaderboardEntryDto> entries = response.entries();
    assertThat(entries).hasSize(6);

    assertThat(entries.get(0).rank()).isEqualTo(1);
    assertThat(entries.get(0).userId()).isEqualTo(earlierStart.getId());
    assertThat(entries.get(0).twrPct()).isEqualByComparingTo("12.50");

    assertThat(entries.get(1).rank()).isEqualTo(1);
    assertThat(entries.get(1).userId()).isEqualTo(laterStart.getId());

    assertThat(entries.get(2).rank()).isEqualTo(3);
    assertThat(entries.get(2).userId()).isEqualTo(nameA.getId());

    assertThat(entries.get(3).rank()).isEqualTo(3);
    assertThat(entries.get(3).userId()).isEqualTo(viewer.getId());
    assertThat(entries.get(3).self()).isTrue();

    assertThat(entries.get(4).rank()).isNull();
    assertThat(entries.get(4).twrPct()).isNull();
    assertThat(entries.get(4).status()).isIn(LeaderboardStatus.EMPTY, LeaderboardStatus.DEGRADED);

    assertThat(entries.get(5).rank()).isNull();
    assertThat(entries.get(5).twrPct()).isNull();
    assertThat(entries.get(5).status()).isIn(LeaderboardStatus.EMPTY, LeaderboardStatus.DEGRADED);
  }

  @Test
  void getLeaderboard_omitsNonOptedInFriendsAndSelfWhenViewerNotOptedIn() {
    User viewer = user("viewer@ex.pl", "Viewer", "Self", Currency.PLN, null);
    User optedInFriend = user("in@ex.pl", "Opted", "In", Currency.PLN, UUID.randomUUID());
    User hiddenFriend = user("hid@ex.pl", "Hidden", "Friend", Currency.PLN, null);

    when(userRepository.findById(viewer.getId())).thenReturn(Optional.of(viewer));
    when(friendshipRepository.findAllAcceptedForUser(viewer.getId()))
        .thenReturn(
            List.of(
                accepted(viewer.getId(), optedInFriend.getId()),
                accepted(viewer.getId(), hiddenFriend.getId())));
    when(userRepository.findAllById(anyCollection()))
        .thenReturn(List.of(optedInFriend, hiddenFriend));
    when(snapshotRepository.findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
            anyCollection(), eq(Currency.PLN), eq(Timeframe.YTD)))
        .thenReturn(
            List.of(
                ranked(
                    optedInFriend.getLeaderboardPortfolioId(),
                    "5.25",
                    LocalDate.of(2026, 2, 1))));

    LeaderboardResponse response = queryService.getLeaderboard(viewer.getId(), Timeframe.YTD);

    assertThat(response.mySelectedPortfolioId()).isNull();
    assertThat(response.entries()).hasSize(1);
    assertThat(response.entries().getFirst().userId()).isEqualTo(optedInFriend.getId());
    assertThat(response.entries().getFirst().rank()).isEqualTo(1);
    assertThat(response.entries().getFirst().self()).isFalse();
  }

  @Test
  void getLeaderboard_triggersOnDemandSnapshotWhenMissingForViewerCurrency() {
    User viewer = user("viewer@ex.pl", "Viewer", "Usd", Currency.USD, null);
    UUID friendPortfolioId = UUID.randomUUID();
    User friend = user("fr@ex.pl", "Friend", "Eur", Currency.EUR, friendPortfolioId);

    when(userRepository.findById(viewer.getId())).thenReturn(Optional.of(viewer));
    when(friendshipRepository.findAllAcceptedForUser(viewer.getId()))
        .thenReturn(List.of(accepted(viewer.getId(), friend.getId())));
    when(userRepository.findAllById(anyCollection())).thenReturn(List.of(friend));
    when(snapshotRepository.findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
            anyCollection(), eq(Currency.USD), eq(Timeframe.ONE_MONTH)))
        .thenReturn(List.of())
        .thenReturn(List.of(ranked(friendPortfolioId, "3.10", LocalDate.of(2026, 1, 15))));

    LeaderboardResponse response =
        queryService.getLeaderboard(viewer.getId(), Timeframe.ONE_MONTH);

    verify(snapshotService).ensureSnapshots(friendPortfolioId, Currency.USD);
    assertThat(response.targetCurrency()).isEqualTo("USD");
    assertThat(response.entries()).hasSize(1);
    assertThat(response.entries().getFirst().twrPct()).isEqualByComparingTo("3.10");
  }

  @Test
  void getLeaderboard_refreshesStaleSnapshotWhenSnapshotDateIsBeforeToday() {
    User viewer = user("viewer@ex.pl", "Viewer", "Pln", Currency.PLN, null);
    UUID friendPortfolioId = UUID.randomUUID();
    User friend = user("fr@ex.pl", "Friend", "Pln", Currency.PLN, friendPortfolioId);

    LeaderboardSnapshot staleSnapshot =
        ranked(friendPortfolioId, "4.00", LocalDate.of(2026, 1, 10));
    staleSnapshot.setSnapshotDate(TODAY.minusDays(1));
    LeaderboardSnapshot freshSnapshot =
        ranked(friendPortfolioId, "9.50", LocalDate.of(2026, 1, 10));

    when(userRepository.findById(viewer.getId())).thenReturn(Optional.of(viewer));
    when(friendshipRepository.findAllAcceptedForUser(viewer.getId()))
        .thenReturn(List.of(accepted(viewer.getId(), friend.getId())));
    when(userRepository.findAllById(anyCollection())).thenReturn(List.of(friend));
    when(snapshotRepository.findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
            anyCollection(), eq(Currency.PLN), eq(Timeframe.YTD)))
        .thenReturn(List.of(staleSnapshot))
        .thenReturn(List.of(freshSnapshot));

    LeaderboardResponse response = queryService.getLeaderboard(viewer.getId(), Timeframe.YTD);

    verify(snapshotService).ensureSnapshots(friendPortfolioId, Currency.PLN);
    assertThat(response.snapshotDate()).isEqualTo(TODAY);
    assertThat(response.entries()).hasSize(1);
    assertThat(response.entries().getFirst().rank()).isEqualTo(1);
    assertThat(response.entries().getFirst().twrPct()).isEqualByComparingTo("9.50");
  }

  @Test
  void getLeaderboard_runsEnsureSnapshotsOutsideTransactionAndDegradesGracefullyOnFailure() {
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    LeaderboardQueryService txAwareService =
        new LeaderboardQueryService(
            userRepository,
            friendshipRepository,
            snapshotRepository,
            snapshotService,
            FIXED_CLOCK,
            txManager);

    User viewer = user("viewer@ex.pl", "Viewer", "Pln", Currency.PLN, null);
    UUID healthyPortfolioId = UUID.randomUUID();
    UUID failingPortfolioId = UUID.randomUUID();
    User healthyFriend = user("ok@ex.pl", "Healthy", "Friend", Currency.PLN, healthyPortfolioId);
    User failingFriend = user("bad@ex.pl", "Failing", "Friend", Currency.PLN, failingPortfolioId);

    List<Boolean> readTxActiveStates = new ArrayList<>();
    when(userRepository.findById(viewer.getId()))
        .thenAnswer(
            inv -> {
              readTxActiveStates.add(
                  TransactionSynchronizationManager.isActualTransactionActive()
                      && TransactionSynchronizationManager.isCurrentTransactionReadOnly());
              return Optional.of(viewer);
            });
    when(friendshipRepository.findAllAcceptedForUser(viewer.getId()))
        .thenReturn(
            List.of(
                accepted(viewer.getId(), healthyFriend.getId()),
                accepted(viewer.getId(), failingFriend.getId())));
    when(userRepository.findAllById(anyCollection()))
        .thenReturn(List.of(healthyFriend, failingFriend));

    LeaderboardSnapshot healthySnap =
        ranked(healthyPortfolioId, "11.25", LocalDate.of(2026, 1, 10));
    when(snapshotRepository.findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
            anyCollection(), eq(Currency.PLN), eq(Timeframe.YTD)))
        .thenAnswer(
            inv -> {
              readTxActiveStates.add(
                  TransactionSynchronizationManager.isActualTransactionActive()
                      && TransactionSynchronizationManager.isCurrentTransactionReadOnly());
              return List.of(healthySnap);
            });

    AtomicReference<Boolean> txActiveDuringEnsure = new AtomicReference<>();
    doAnswer(
            inv -> {
              txActiveDuringEnsure.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              throw new DataIntegrityViolationException("concurrent insert race");
            })
        .when(snapshotService)
        .ensureSnapshots(failingPortfolioId, Currency.PLN);

    LeaderboardResponse response = txAwareService.getLeaderboard(viewer.getId(), Timeframe.YTD);

    assertThat(txActiveDuringEnsure.get()).isFalse();
    assertThat(readTxActiveStates).containsExactly(true, true, true);
    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRED, true, "COMMIT"),
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRED, true, "COMMIT"));

    assertThat(response.entries()).hasSize(2);
    assertThat(response.entries().get(0).userId()).isEqualTo(healthyFriend.getId());
    assertThat(response.entries().get(0).rank()).isEqualTo(1);
    assertThat(response.entries().get(0).twrPct()).isEqualByComparingTo("11.25");
    assertThat(response.entries().get(1).userId()).isEqualTo(failingFriend.getId());
    assertThat(response.entries().get(1).rank()).isNull();
    assertThat(response.entries().get(1).status()).isEqualTo(LeaderboardStatus.DEGRADED);
  }

  private static User user(
      String email, String firstName, String lastName, Currency baseCurrency, UUID portfolioId) {
    User user = new User(email, "hash", firstName, lastName, Role.USER, baseCurrency);
    user.setId(UUID.randomUUID());
    user.setFriendCode("AAAA2222");
    user.setLeaderboardPortfolioId(portfolioId);
    return user;
  }

  private static Friendship accepted(UUID u1, UUID u2) {
    Friendship f = new Friendship();
    f.setId(UUID.randomUUID());
    f.setRequesterId(u1);
    f.setAddresseeId(u2);
    f.setStatus(FriendshipStatus.ACCEPTED);
    return f;
  }

  private static LeaderboardSnapshot ranked(UUID portfolioId, String twr, LocalDate startDate) {
    LeaderboardSnapshot s = new LeaderboardSnapshot();
    s.setPortfolioId(portfolioId);
    s.setTargetCurrency(Currency.PLN);
    s.setTimeframe(Timeframe.YTD);
    s.setSnapshotDate(TODAY);
    s.setTwrPct(new BigDecimal(twr));
    s.setPortfolioStartDate(startDate);
    s.setPartialPeriod(startDate.isAfter(LocalDate.of(2026, 1, 1)));
    s.setStatus(LeaderboardStatus.RANKED);
    return s;
  }

  private static LeaderboardSnapshot statusOnly(UUID portfolioId, LeaderboardStatus status) {
    LeaderboardSnapshot s = new LeaderboardSnapshot();
    s.setPortfolioId(portfolioId);
    s.setTargetCurrency(Currency.PLN);
    s.setTimeframe(Timeframe.YTD);
    s.setSnapshotDate(TODAY);
    s.setTwrPct(null);
    s.setPortfolioStartDate(null);
    s.setPartialPeriod(false);
    s.setStatus(status);
    return s;
  }
}
