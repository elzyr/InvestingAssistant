package pl.investassist.social.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.dto.LeaderboardEntryDto;
import pl.investassist.social.dto.LeaderboardResponse;
import pl.investassist.social.entity.LeaderboardSnapshot;
import pl.investassist.social.enums.LeaderboardStatus;
import pl.investassist.social.repository.FriendshipRepository;
import pl.investassist.social.repository.LeaderboardSnapshotRepository;

@Service
public class LeaderboardQueryService {

  private static final Logger log = LoggerFactory.getLogger(LeaderboardQueryService.class);

  private record Participant(User user, boolean self) {}

  private record Candidate(
      UUID userId,
      String displayName,
      boolean self,
      BigDecimal twrPct,
      LocalDate portfolioStartDate,
      boolean partialPeriod,
      LeaderboardStatus status) {}

  private record QueryContext(
      Currency targetCurrency,
      UUID selectedPortfolioId,
      List<Participant> participants,
      Set<UUID> portfolioIds,
      Map<UUID, LeaderboardSnapshot> snapshotsByPortfolio) {}

  private final UserRepository userRepository;
  private final FriendshipRepository friendshipRepository;
  private final LeaderboardSnapshotRepository snapshotRepository;
  private final LeaderboardSnapshotService snapshotService;
  private final Clock clock;
  private final TransactionTemplate readOnlyTxTemplate;

  @Autowired
  public LeaderboardQueryService(
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      LeaderboardSnapshotRepository snapshotRepository,
      LeaderboardSnapshotService snapshotService,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.userRepository = userRepository;
    this.friendshipRepository = friendshipRepository;
    this.snapshotRepository = snapshotRepository;
    this.snapshotService = snapshotService;
    this.clock = clock;
    if (transactionManager != null) {
      TransactionTemplate template = new TransactionTemplate(transactionManager);
      template.setReadOnly(true);
      this.readOnlyTxTemplate = template;
    } else {
      this.readOnlyTxTemplate = null;
    }
  }

  public LeaderboardQueryService(
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      LeaderboardSnapshotRepository snapshotRepository,
      LeaderboardSnapshotService snapshotService,
      Clock clock) {
    this(
        userRepository,
        friendshipRepository,
        snapshotRepository,
        snapshotService,
        clock,
        null);
  }

  public LeaderboardResponse getLeaderboard(UUID userId, Timeframe timeframe) {
    Timeframe resolvedTimeframe = timeframe != null ? timeframe : Timeframe.YTD;
    LocalDate today = LocalDate.now(clock);

    QueryContext context = executeReadOnly(() -> loadQueryContext(userId, resolvedTimeframe));
    Currency targetCurrency = context.targetCurrency();

    if (context.participants().isEmpty()) {
      return new LeaderboardResponse(
          resolvedTimeframe,
          targetCurrency.name(),
          today,
          context.selectedPortfolioId(),
          List.of());
    }

    Map<UUID, LeaderboardSnapshot> snapshotsByPortfolio = context.snapshotsByPortfolio();
    List<UUID> missingOrStale = new ArrayList<>();
    for (UUID portfolioId : context.portfolioIds()) {
      LeaderboardSnapshot snap = snapshotsByPortfolio.get(portfolioId);
      if (snap == null || snap.getSnapshotDate() == null || snap.getSnapshotDate().isBefore(today)) {
        missingOrStale.add(portfolioId);
      }
    }
    if (!missingOrStale.isEmpty()) {
      for (UUID portfolioId : missingOrStale) {
        try {
          snapshotService.ensureSnapshots(portfolioId, targetCurrency);
        } catch (RuntimeException ex) {
          log.warn(
              "On-demand leaderboard snapshot failed for portfolio={} currency={}: {}",
              portfolioId,
              targetCurrency,
              ex.getMessage());
        }
      }
      snapshotsByPortfolio =
          executeReadOnly(
              () -> loadSnapshots(context.portfolioIds(), targetCurrency, resolvedTimeframe));
    }

    List<Candidate> rankedCandidates = new ArrayList<>();
    List<Candidate> bottomCandidates = new ArrayList<>();
    LocalDate snapshotDate = today;

    for (Participant participant : context.participants()) {
      User user = participant.user();
      LeaderboardSnapshot snap = snapshotsByPortfolio.get(user.getLeaderboardPortfolioId());
      String displayName = SocialUsers.displayName(user);
      if (snap == null) {
        bottomCandidates.add(
            new Candidate(
                user.getId(),
                displayName,
                participant.self(),
                null,
                null,
                false,
                LeaderboardStatus.DEGRADED));
        continue;
      }
      if (snap.getSnapshotDate() != null) {
        snapshotDate = snap.getSnapshotDate();
      }
      if (snap.getStatus() == LeaderboardStatus.RANKED && snap.getTwrPct() != null) {
        rankedCandidates.add(
            new Candidate(
                user.getId(),
                displayName,
                participant.self(),
                snap.getTwrPct(),
                snap.getPortfolioStartDate(),
                snap.isPartialPeriod(),
                LeaderboardStatus.RANKED));
      } else {
        LeaderboardStatus status =
            snap.getStatus() == LeaderboardStatus.EMPTY
                ? LeaderboardStatus.EMPTY
                : LeaderboardStatus.DEGRADED;
        bottomCandidates.add(
            new Candidate(
                user.getId(),
                displayName,
                participant.self(),
                null,
                snap.getPortfolioStartDate(),
                snap.isPartialPeriod(),
                status));
      }
    }

    rankedCandidates.sort(
        Comparator.comparing(Candidate::twrPct, Comparator.reverseOrder())
            .thenComparing(
                Candidate::portfolioStartDate,
                Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Candidate::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Candidate::userId));

    bottomCandidates.sort(
        Comparator.comparing(Candidate::status)
            .thenComparing(Candidate::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Candidate::userId));

    List<LeaderboardEntryDto> entries =
        new ArrayList<>(rankedCandidates.size() + bottomCandidates.size());
    int position = 0;
    Integer previousRank = null;
    BigDecimal previousTwr = null;
    for (Candidate candidate : rankedCandidates) {
      position++;
      int rank;
      if (previousTwr != null && candidate.twrPct().compareTo(previousTwr) == 0) {
        rank = previousRank;
      } else {
        rank = position;
        previousRank = rank;
        previousTwr = candidate.twrPct();
      }
      entries.add(
          new LeaderboardEntryDto(
              rank,
              candidate.userId(),
              candidate.displayName(),
              candidate.self(),
              candidate.twrPct(),
              candidate.portfolioStartDate(),
              candidate.partialPeriod(),
              LeaderboardStatus.RANKED));
    }

    for (Candidate candidate : bottomCandidates) {
      entries.add(
          new LeaderboardEntryDto(
              null,
              candidate.userId(),
              candidate.displayName(),
              candidate.self(),
              null,
              candidate.portfolioStartDate(),
              candidate.partialPeriod(),
              candidate.status()));
    }

    LocalDate effectiveSnapshotDate =
        snapshotsByPortfolio.values().stream()
            .map(LeaderboardSnapshot::getSnapshotDate)
            .filter(Objects::nonNull)
            .max(LocalDate::compareTo)
            .orElse(snapshotDate);

    return new LeaderboardResponse(
        resolvedTimeframe,
        targetCurrency.name(),
        effectiveSnapshotDate,
        context.selectedPortfolioId(),
        entries);
  }

  private QueryContext loadQueryContext(UUID userId, Timeframe resolvedTimeframe) {
    User viewer =
        userRepository
            .findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
    Currency targetCurrency =
        viewer.getBaseCurrency() != null ? viewer.getBaseCurrency() : Currency.PLN;
    List<User> friends = SocialUsers.acceptedFriendsOf(userId, friendshipRepository, userRepository);

    List<Participant> participants = new ArrayList<>();
    for (User friend : friends) {
      if (friend.getLeaderboardPortfolioId() != null) {
        participants.add(new Participant(friend, false));
      }
    }
    if (viewer.getLeaderboardPortfolioId() != null) {
      participants.add(new Participant(viewer, true));
    }
    if (participants.isEmpty()) {
      return new QueryContext(
          targetCurrency, viewer.getLeaderboardPortfolioId(), List.of(), Set.of(), Map.of());
    }

    Set<UUID> portfolioIds =
        participants.stream()
            .map(p -> p.user().getLeaderboardPortfolioId())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    Map<UUID, LeaderboardSnapshot> snapshotsByPortfolio =
        loadSnapshots(portfolioIds, targetCurrency, resolvedTimeframe);
    return new QueryContext(
        targetCurrency,
        viewer.getLeaderboardPortfolioId(),
        participants,
        portfolioIds,
        snapshotsByPortfolio);
  }

  private <T> T executeReadOnly(Supplier<T> action) {
    if (readOnlyTxTemplate == null) {
      return action.get();
    }
    return readOnlyTxTemplate.execute(status -> action.get());
  }

  private Map<UUID, LeaderboardSnapshot> loadSnapshots(
      Set<UUID> portfolioIds, Currency targetCurrency, Timeframe timeframe) {
    return snapshotRepository
        .findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(portfolioIds, targetCurrency, timeframe)
        .stream()
        .collect(Collectors.toMap(LeaderboardSnapshot::getPortfolioId, Function.identity()));
  }
}
