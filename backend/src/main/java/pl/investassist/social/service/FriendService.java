package pl.investassist.social.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.AccessDeniedException;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.service.PortfolioService;
import pl.investassist.social.dto.FriendCodeResponse;
import pl.investassist.social.dto.FriendDto;
import pl.investassist.social.dto.FriendRequestActionResponse;
import pl.investassist.social.dto.FriendRequestDto;
import pl.investassist.social.dto.FriendsOverviewResponse;
import pl.investassist.social.dto.LeaderboardPortfolioResponse;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.repository.FriendshipRepository;

@Service
public class FriendService {

  public static final int MAX_FRIENDS = 50;
  public static final int MAX_OUTGOING_PENDING = 20;

  private static final Logger log = LoggerFactory.getLogger(FriendService.class);

  private final UserRepository userRepository;
  private final FriendshipRepository friendshipRepository;
  private final PortfolioService portfolioService;
  private final LeaderboardSnapshotService snapshotService;
  private final FriendCodeGenerator friendCodeGenerator;
  private final TransactionTemplate txTemplate;

  @Autowired
  public FriendService(
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      PortfolioService portfolioService,
      LeaderboardSnapshotService snapshotService,
      FriendCodeGenerator friendCodeGenerator,
      PlatformTransactionManager transactionManager) {
    this.userRepository = userRepository;
    this.friendshipRepository = friendshipRepository;
    this.portfolioService = portfolioService;
    this.snapshotService = snapshotService;
    this.friendCodeGenerator = friendCodeGenerator;
    this.txTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
  }

  public FriendService(
      UserRepository userRepository,
      FriendshipRepository friendshipRepository,
      PortfolioService portfolioService,
      LeaderboardSnapshotService snapshotService,
      FriendCodeGenerator friendCodeGenerator) {
    this(
        userRepository,
        friendshipRepository,
        portfolioService,
        snapshotService,
        friendCodeGenerator,
        null);
  }

  @Transactional(readOnly = true)
  public FriendsOverviewResponse getOverview(UUID userId) {
    User me = requireUser(userId);
    List<Friendship> friendships = friendshipRepository.findAllForUser(userId);
    Set<UUID> otherUserIds =
        friendships.stream()
            .map(f -> SocialUsers.otherUserId(f, userId))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    Map<UUID, User> usersById =
        otherUserIds.isEmpty()
            ? Map.of()
            : userRepository.findAllById(otherUserIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

    List<FriendDto> friends = new ArrayList<>();
    List<FriendRequestDto> incoming = new ArrayList<>();
    List<FriendRequestDto> outgoing = new ArrayList<>();

    for (Friendship friendship : friendships) {
      UUID otherId = SocialUsers.otherUserId(friendship, userId);
      User other = usersById.get(otherId);
      if (other == null) {
        continue;
      }
      String displayName = SocialUsers.displayName(other);
      if (friendship.getStatus() == FriendshipStatus.ACCEPTED) {
        friends.add(
            new FriendDto(
                friendship.getId(),
                other.getId(),
                displayName,
                other.getLeaderboardPortfolioId() != null));
      } else if (friendship.getAddresseeId().equals(userId)) {
        incoming.add(
            new FriendRequestDto(
                friendship.getId(), other.getId(), displayName, friendship.getCreatedAt()));
      } else {
        outgoing.add(
            new FriendRequestDto(
                friendship.getId(), other.getId(), displayName, friendship.getCreatedAt()));
      }
    }

    friends.sort(Comparator.comparing(FriendDto::displayName, String.CASE_INSENSITIVE_ORDER));
    return new FriendsOverviewResponse(
        me.getFriendCode(),
        me.getLeaderboardPortfolioId(),
        friends,
        incoming,
        outgoing);
  }

  public FriendRequestActionResponse sendRequest(UUID userId, String rawFriendCode) {
    try {
      return executeInTransaction(() -> doSendRequest(userId, rawFriendCode));
    } catch (DataIntegrityViolationException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "error.friendship_already_exists");
    }
  }

  private FriendRequestActionResponse doSendRequest(UUID userId, String rawFriendCode) {
    User me = requireUser(userId);
    String normalizedCode = FriendCodeGenerator.normalize(rawFriendCode);
    if (normalizedCode.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "error.bad_request");
    }
    if (normalizedCode.equals(me.getFriendCode())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "error.cannot_add_self");
    }

    User target =
        userRepository
            .findByFriendCode(normalizedCode)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "error.invalid_friend_code"));
    if (target.getId().equals(userId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "error.cannot_add_self");
    }

    lockUsersInOrder(userId, target.getId());

    Optional<Friendship> existingOpt =
        friendshipRepository.findBetweenUsers(userId, target.getId());
    if (existingOpt.isPresent()) {
      Friendship existing = existingOpt.get();
      if (existing.getStatus() == FriendshipStatus.ACCEPTED
          || existing.getRequesterId().equals(userId)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "error.friendship_already_exists");
      }
      enforceFriendCapacity(userId, target.getId(), HttpStatus.BAD_REQUEST);
      existing.setStatus(FriendshipStatus.ACCEPTED);
      Friendship promoted = friendshipRepository.save(existing);
      return new FriendRequestActionResponse(promoted.getId(), FriendshipStatus.ACCEPTED);
    }

    enforceFriendCapacity(userId, target.getId(), HttpStatus.BAD_REQUEST);
    if (friendshipRepository.countByRequesterIdAndStatus(userId, FriendshipStatus.PENDING)
        >= MAX_OUTGOING_PENDING) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "error.pending_limit_reached");
    }

    Friendship created = new Friendship(userId, target.getId(), FriendshipStatus.PENDING);
    Friendship saved = friendshipRepository.save(created);
    return new FriendRequestActionResponse(saved.getId(), FriendshipStatus.PENDING);
  }

  public FriendDto acceptRequest(UUID userId, UUID friendshipId) {
    Friendship preview = requireFriendship(friendshipId);
    if (!preview.getAddresseeId().equals(userId)) {
      throw new AccessDeniedException("error.access_denied");
    }
    if (preview.getStatus() != FriendshipStatus.PENDING) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "error.friendship_already_exists");
    }

    return executeInTransaction(
        () -> {
          lockUsersInOrder(preview.getRequesterId(), userId);
          Friendship friendship = requireFriendship(friendshipId);
          if (!friendship.getAddresseeId().equals(userId)) {
            throw new AccessDeniedException("error.access_denied");
          }
          if (friendship.getStatus() != FriendshipStatus.PENDING) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT, "error.friendship_already_exists");
          }

          enforceFriendCapacity(friendship.getRequesterId(), userId, HttpStatus.CONFLICT);
          friendship.setStatus(FriendshipStatus.ACCEPTED);
          friendshipRepository.save(friendship);

          User requester = requireUser(friendship.getRequesterId());
          return new FriendDto(
              friendship.getId(),
              requester.getId(),
              SocialUsers.displayName(requester),
              requester.getLeaderboardPortfolioId() != null);
        });
  }

  @Transactional
  public void rejectRequest(UUID userId, UUID friendshipId) {
    Friendship friendship = requireFriendship(friendshipId);
    if (!friendship.getAddresseeId().equals(userId)
        || friendship.getStatus() != FriendshipStatus.PENDING) {
      throw new AccessDeniedException("error.access_denied");
    }
    friendshipRepository.delete(friendship);
  }

  @Transactional
  public void cancelRequest(UUID userId, UUID friendshipId) {
    Friendship friendship = requireFriendship(friendshipId);
    if (!friendship.getRequesterId().equals(userId)
        || friendship.getStatus() != FriendshipStatus.PENDING) {
      throw new AccessDeniedException("error.access_denied");
    }
    friendshipRepository.delete(friendship);
  }

  @Transactional
  public void removeFriend(UUID userId, UUID friendshipId) {
    Friendship friendship = requireFriendship(friendshipId);
    boolean participant =
        friendship.getRequesterId().equals(userId) || friendship.getAddresseeId().equals(userId);
    if (!participant || friendship.getStatus() != FriendshipStatus.ACCEPTED) {
      throw new AccessDeniedException("error.access_denied");
    }
    friendshipRepository.delete(friendship);
  }

  @Transactional
  public FriendCodeResponse regenerateCode(UUID userId) {
    User me = requireUser(userId);
    String currentCode = me.getFriendCode();
    String nextCode =
        friendCodeGenerator.generateUnique(
            code -> code.equals(currentCode) || userRepository.existsByFriendCode(code));
    me.setFriendCode(nextCode);
    userRepository.save(me);
    return new FriendCodeResponse(nextCode);
  }

  public LeaderboardPortfolioResponse updateLeaderboardPortfolio(UUID userId, UUID portfolioId) {
    if (portfolioId == null) {
      return executeInTransaction(
          () -> {
            User me = requireUser(userId);
            me.setLeaderboardPortfolioId(null);
            userRepository.save(me);
            return new LeaderboardPortfolioResponse(null);
          });
    }

    Set<Currency> targetCurrencies =
        executeInTransaction(
            () -> {
              User me = requireUser(userId);
              Portfolio portfolio =
                  portfolioService.validateAndGetPortfolioEntity(userId, portfolioId);
              me.setLeaderboardPortfolioId(portfolio.getId());
              userRepository.save(me);
              List<User> friends =
                  SocialUsers.acceptedFriendsOf(userId, friendshipRepository, userRepository);
              return SocialUsers.targetCurrenciesFor(me, friends);
            });

    try {
      snapshotService.refreshPortfolio(portfolioId, targetCurrencies);
    } catch (RuntimeException ex) {
      log.warn(
          "Immediate leaderboard snapshot refresh failed for portfolio={}: {}",
          portfolioId,
          ex.getMessage());
    }
    return new LeaderboardPortfolioResponse(portfolioId);
  }

  private void lockUsersInOrder(UUID userA, UUID userB) {
    if (userA.compareTo(userB) <= 0) {
      userRepository.findByIdForUpdate(userA);
      if (!userA.equals(userB)) {
        userRepository.findByIdForUpdate(userB);
      }
    } else {
      userRepository.findByIdForUpdate(userB);
      userRepository.findByIdForUpdate(userA);
    }
  }

  private <T> T executeInTransaction(Supplier<T> action) {
    if (txTemplate == null) {
      return action.get();
    }
    return txTemplate.execute(status -> action.get());
  }

  private void enforceFriendCapacity(UUID userA, UUID userB, HttpStatus errorStatus) {
    if (friendshipRepository.countAcceptedForUser(userA) >= MAX_FRIENDS
        || friendshipRepository.countAcceptedForUser(userB) >= MAX_FRIENDS) {
      throw new ResponseStatusException(errorStatus, "error.friend_limit_reached");
    }
  }

  private User requireUser(UUID userId) {
    return userRepository
        .findById(userId)
        .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
  }

  private Friendship requireFriendship(UUID friendshipId) {
    return friendshipRepository
        .findById(friendshipId)
        .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
  }
}
