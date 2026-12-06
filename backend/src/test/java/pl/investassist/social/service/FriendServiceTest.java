package pl.investassist.social.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.RecordingTransactionManager;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.AccessDeniedException;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.service.PortfolioService;
import pl.investassist.social.dto.FriendCodeResponse;
import pl.investassist.social.dto.FriendDto;
import pl.investassist.social.dto.FriendRequestActionResponse;
import pl.investassist.social.dto.FriendsOverviewResponse;
import pl.investassist.social.dto.LeaderboardPortfolioResponse;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.repository.FriendshipRepository;

class FriendServiceTest {

  private static final String ALLOWED_CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private UserRepository userRepository;
  private FriendshipRepository friendshipRepository;
  private PortfolioService portfolioService;
  private LeaderboardSnapshotService snapshotService;
  private FriendService friendService;

  @BeforeEach
  void setUp() {
    userRepository = mock(UserRepository.class);
    friendshipRepository = mock(FriendshipRepository.class);
    portfolioService = mock(PortfolioService.class);
    snapshotService = mock(LeaderboardSnapshotService.class);
    friendService =
        new FriendService(
            userRepository,
            friendshipRepository,
            portfolioService,
            snapshotService,
            new FriendCodeGenerator());
  }

  @Test
  void sendRequest_createsPendingFriendshipForValidNormalizedCode() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("BBBB3333")).thenReturn(Optional.of(bob));
    when(friendshipRepository.findBetweenUsers(alice.getId(), bob.getId()))
        .thenReturn(Optional.empty());
    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(0L);
    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(0L);
    when(friendshipRepository.countByRequesterIdAndStatus(alice.getId(), FriendshipStatus.PENDING))
        .thenReturn(0L);
    when(friendshipRepository.save(any(Friendship.class)))
        .thenAnswer(
            inv -> {
              Friendship f = inv.getArgument(0);
              f.setId(UUID.randomUUID());
              return f;
            });

    FriendRequestActionResponse response = friendService.sendRequest(alice.getId(), "  bbbb3333 ");

    assertThat(response.friendshipId()).isNotNull();
    assertThat(response.status()).isEqualTo(FriendshipStatus.PENDING);

    ArgumentCaptor<Friendship> captor = ArgumentCaptor.forClass(Friendship.class);
    verify(friendshipRepository).save(captor.capture());
    assertThat(captor.getValue().getRequesterId()).isEqualTo(alice.getId());
    assertThat(captor.getValue().getAddresseeId()).isEqualTo(bob.getId());
    assertThat(captor.getValue().getStatus()).isEqualTo(FriendshipStatus.PENDING);
  }

  @Test
  void sendRequest_rejectsSelfCodeWithBadRequest() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));

    assertThatThrownBy(() -> friendService.sendRequest(alice.getId(), "aaaa2222"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(rse.getReason()).isEqualTo("error.cannot_add_self");
            });
  }

  @Test
  void sendRequest_rejectsUnknownOrOldRotatedCodeWithNotFound() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("ZZZZ9999")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> friendService.sendRequest(alice.getId(), "ZZZZ9999"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
              assertThat(rse.getReason()).isEqualTo("error.invalid_friend_code");
            });
  }

  @Test
  void sendRequest_promotesInversePendingRequestToAccepted() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    Friendship inverse = friendship(alice.getId(), bob.getId(), FriendshipStatus.PENDING);

    when(userRepository.findById(bob.getId())).thenReturn(Optional.of(bob));
    when(userRepository.findByFriendCode("AAAA2222")).thenReturn(Optional.of(alice));
    when(friendshipRepository.findBetweenUsers(bob.getId(), alice.getId()))
        .thenReturn(Optional.of(inverse));
    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(10L);
    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(10L);
    when(friendshipRepository.save(any(Friendship.class))).thenAnswer(inv -> inv.getArgument(0));

    FriendRequestActionResponse response = friendService.sendRequest(bob.getId(), "AAAA2222");

    assertThat(response.friendshipId()).isEqualTo(inverse.getId());
    assertThat(response.status()).isEqualTo(FriendshipStatus.ACCEPTED);
    assertThat(inverse.getStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
  }

  @Test
  void sendRequest_rejectsDuplicateOutgoingOrAlreadyAcceptedWithConflict() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    Friendship existing = friendship(alice.getId(), bob.getId(), FriendshipStatus.PENDING);

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("BBBB3333")).thenReturn(Optional.of(bob));
    when(friendshipRepository.findBetweenUsers(alice.getId(), bob.getId()))
        .thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> friendService.sendRequest(alice.getId(), "BBBB3333"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friendship_already_exists");
            });
  }

  @Test
  void sendRequest_enforcesOutgoingPendingLimitOf20() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("BBBB3333")).thenReturn(Optional.of(bob));
    when(friendshipRepository.findBetweenUsers(alice.getId(), bob.getId()))
        .thenReturn(Optional.empty());
    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(0L);
    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(0L);
    when(friendshipRepository.countByRequesterIdAndStatus(alice.getId(), FriendshipStatus.PENDING))
        .thenReturn(20L);

    assertThatThrownBy(() -> friendService.sendRequest(alice.getId(), "BBBB3333"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode().value()).isIn(400, 422);
              assertThat(rse.getReason()).isEqualTo("error.pending_limit_reached");
            });
  }

  @Test
  void sendRequest_enforcesMaxFriendsLimitOf50() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("BBBB3333")).thenReturn(Optional.of(bob));
    when(friendshipRepository.findBetweenUsers(alice.getId(), bob.getId()))
        .thenReturn(Optional.empty());
    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(50L);

    assertThatThrownBy(() -> friendService.sendRequest(alice.getId(), "BBBB3333"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(rse.getReason()).isEqualTo("error.friend_limit_reached");
            });
  }

  @Test
  void acceptRequest_enforcesAddresseeLimitAndReturnsFriendDtoWithoutEmail() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    alice.setLeaderboardPortfolioId(UUID.randomUUID());
    Friendship pending = friendship(alice.getId(), bob.getId(), FriendshipStatus.PENDING);

    when(friendshipRepository.findById(pending.getId())).thenReturn(Optional.of(pending));
    assertThatThrownBy(() -> friendService.acceptRequest(alice.getId(), pending.getId()))
        .isInstanceOf(AccessDeniedException.class);

    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(5L);
    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(50L);
    assertThatThrownBy(() -> friendService.acceptRequest(bob.getId(), pending.getId()))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex ->
                assertThat(((ResponseStatusException) ex).getReason())
                    .isEqualTo("error.friend_limit_reached"));

    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(1L);
    when(friendshipRepository.save(pending)).thenReturn(pending);
    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));

    FriendDto accepted = friendService.acceptRequest(bob.getId(), pending.getId());

    assertThat(pending.getStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
    assertThat(accepted.friendshipId()).isEqualTo(pending.getId());
    assertThat(accepted.userId()).isEqualTo(alice.getId());
    assertThat(accepted.displayName()).isEqualTo("Alice Smith");
    assertThat(accepted.displayName()).doesNotContain("@");
    assertThat(accepted.sharingPortfolio()).isTrue();
  }

  @Test
  void rejectCancelAndRemove_enforceParticipantAndStatusAuthorization() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    User outsider = user("out@secret.pl", "Out", "Sider", "CCCC4444");
    Friendship pending = friendship(alice.getId(), bob.getId(), FriendshipStatus.PENDING);

    when(friendshipRepository.findById(pending.getId())).thenReturn(Optional.of(pending));

    assertThatThrownBy(() -> friendService.rejectRequest(alice.getId(), pending.getId()))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> friendService.cancelRequest(bob.getId(), pending.getId()))
        .isInstanceOf(AccessDeniedException.class);

    friendService.rejectRequest(bob.getId(), pending.getId());
    verify(friendshipRepository).delete(pending);

    Friendship accepted = friendship(alice.getId(), bob.getId(), FriendshipStatus.ACCEPTED);
    when(friendshipRepository.findById(accepted.getId())).thenReturn(Optional.of(accepted));

    assertThatThrownBy(() -> friendService.cancelRequest(alice.getId(), accepted.getId()))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> friendService.removeFriend(outsider.getId(), accepted.getId()))
        .isInstanceOf(AccessDeniedException.class);

    friendService.removeFriend(alice.getId(), accepted.getId());
    verify(friendshipRepository).delete(accepted);

    UUID missingId = UUID.randomUUID();
    when(friendshipRepository.findById(missingId)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> friendService.removeFriend(alice.getId(), missingId))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void regenerateCode_producesDistinct8CharUnambiguousCode() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.existsByFriendCode(any())).thenReturn(false);
    when(userRepository.save(alice)).thenReturn(alice);

    FriendCodeResponse response = friendService.regenerateCode(alice.getId());

    assertThat(response.friendCode()).hasSize(8);
    assertThat(response.friendCode()).isNotEqualTo("AAAA2222");
    assertThat(response.friendCode().chars())
        .allMatch(ch -> ALLOWED_CODE_ALPHABET.indexOf(ch) >= 0);
    assertThat(alice.getFriendCode()).isEqualTo(response.friendCode());
  }

  @Test
  void updateLeaderboardPortfolio_validatesOwnershipAndTriggersSnapshotOrHidesWhenNull() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    UUID portfolioId = UUID.randomUUID();
    Portfolio portfolio = new Portfolio();
    portfolio.setId(portfolioId);
    portfolio.setUserId(alice.getId());
    portfolio.setBaseCurrency(Currency.PLN);

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(portfolioService.validateAndGetPortfolioEntity(alice.getId(), portfolioId))
        .thenReturn(portfolio);
    when(userRepository.save(alice)).thenReturn(alice);
    when(friendshipRepository.findAllAcceptedForUser(alice.getId())).thenReturn(List.of());

    LeaderboardPortfolioResponse selected =
        friendService.updateLeaderboardPortfolio(alice.getId(), portfolioId);

    assertThat(selected.portfolioId()).isEqualTo(portfolioId);
    assertThat(alice.getLeaderboardPortfolioId()).isEqualTo(portfolioId);
    verify(snapshotService).refreshPortfolio(portfolioId, Set.of(Currency.PLN));

    LeaderboardPortfolioResponse hidden =
        friendService.updateLeaderboardPortfolio(alice.getId(), null);

    assertThat(hidden.portfolioId()).isNull();
    assertThat(alice.getLeaderboardPortfolioId()).isNull();

    UUID foreignId = UUID.randomUUID();
    when(portfolioService.validateAndGetPortfolioEntity(alice.getId(), foreignId))
        .thenThrow(new AccessDeniedException("denied"));
    assertThatThrownBy(() -> friendService.updateLeaderboardPortfolio(alice.getId(), foreignId))
        .isInstanceOf(AccessDeniedException.class);
    verify(snapshotService, never()).refreshPortfolio(foreignId, Set.of(Currency.PLN));
  }

  @Test
  void getOverview_returnsFriendsAndRequestsWithoutLeakingEmails() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User hiddenFriend = user("hidden@secret.pl", "Hidden", "Friend", "HHHH5555");
    User incomingUser = user("in@secret.pl", "In", "Coming", "IIII6666");
    User outgoingUser = user("out@secret.pl", "Out", "Going", "OOOO7777");
    alice.setLeaderboardPortfolioId(UUID.randomUUID());

    Friendship accepted = friendship(alice.getId(), hiddenFriend.getId(), FriendshipStatus.ACCEPTED);
    Friendship incoming = friendship(incomingUser.getId(), alice.getId(), FriendshipStatus.PENDING);
    Friendship outgoing = friendship(alice.getId(), outgoingUser.getId(), FriendshipStatus.PENDING);

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(friendshipRepository.findAllForUser(alice.getId()))
        .thenReturn(List.of(accepted, incoming, outgoing));
    when(userRepository.findAllById(any()))
        .thenReturn(List.of(hiddenFriend, incomingUser, outgoingUser));

    FriendsOverviewResponse overview = friendService.getOverview(alice.getId());

    assertThat(overview.myFriendCode()).isEqualTo("AAAA2222");
    assertThat(overview.myLeaderboardPortfolioId()).isEqualTo(alice.getLeaderboardPortfolioId());
    assertThat(overview.friends()).hasSize(1);
    assertThat(overview.friends().getFirst().displayName()).isEqualTo("Hidden Friend");
    assertThat(overview.friends().getFirst().sharingPortfolio()).isFalse();
    assertThat(overview.incomingRequests()).hasSize(1);
    assertThat(overview.incomingRequests().getFirst().displayName()).isEqualTo("In Coming");
    assertThat(overview.outgoingRequests()).hasSize(1);
    assertThat(overview.outgoingRequests().getFirst().displayName()).isEqualTo("Out Going");
    verifyNoInteractions(portfolioService);
  }

  @Test
  void sendRequest_rejectsAddresseeRequestWhenFriendshipIsAlreadyAcceptedWithConflict() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    Friendship accepted = friendship(alice.getId(), bob.getId(), FriendshipStatus.ACCEPTED);

    when(userRepository.findById(bob.getId())).thenReturn(Optional.of(bob));
    when(userRepository.findByFriendCode("AAAA2222")).thenReturn(Optional.of(alice));
    when(friendshipRepository.findBetweenUsers(bob.getId(), alice.getId()))
        .thenReturn(Optional.of(accepted));

    assertThatThrownBy(() -> friendService.sendRequest(bob.getId(), "AAAA2222"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friendship_already_exists");
            });

    verify(friendshipRepository, never()).save(any());
  }

  @Test
  void acceptRequest_rejectsNonPendingFriendshipWithConflictBeforeAndAfterLock() {
    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    Friendship accepted = friendship(alice.getId(), bob.getId(), FriendshipStatus.ACCEPTED);

    when(friendshipRepository.findById(accepted.getId())).thenReturn(Optional.of(accepted));

    assertThatThrownBy(() -> friendService.acceptRequest(bob.getId(), accepted.getId()))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friendship_already_exists");
            });

    Friendship stalePending = friendship(alice.getId(), bob.getId(), FriendshipStatus.PENDING);
    Friendship concurrentlyAccepted =
        friendship(alice.getId(), bob.getId(), FriendshipStatus.ACCEPTED);
    concurrentlyAccepted.setId(stalePending.getId());
    when(friendshipRepository.findById(stalePending.getId()))
        .thenReturn(Optional.of(stalePending))
        .thenReturn(Optional.of(concurrentlyAccepted));

    assertThatThrownBy(() -> friendService.acceptRequest(bob.getId(), stalePending.getId()))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friendship_already_exists");
            });

    verify(friendshipRepository, never()).save(any());
  }

  @Test
  void sendRequest_translatesCommitTimeUniqueConstraintViolationToConflict() {
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    txManager.failCommitWith = new DataIntegrityViolationException("uq_friendships_pair");
    FriendService txAwareService =
        new FriendService(
            userRepository,
            friendshipRepository,
            portfolioService,
            snapshotService,
            new FriendCodeGenerator(),
            txManager);

    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    User bob = user("bob@secret.pl", "Bob", "Jones", "BBBB3333");
    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(userRepository.findByFriendCode("BBBB3333")).thenReturn(Optional.of(bob));
    when(friendshipRepository.findBetweenUsers(alice.getId(), bob.getId()))
        .thenReturn(Optional.empty());
    when(friendshipRepository.countAcceptedForUser(alice.getId())).thenReturn(0L);
    when(friendshipRepository.countAcceptedForUser(bob.getId())).thenReturn(0L);
    when(friendshipRepository.countByRequesterIdAndStatus(alice.getId(), FriendshipStatus.PENDING))
        .thenReturn(0L);
    when(friendshipRepository.save(any(Friendship.class)))
        .thenAnswer(
            inv -> {
              Friendship f = inv.getArgument(0);
              f.setId(UUID.randomUUID());
              return f;
            });

    assertThatThrownBy(() -> txAwareService.sendRequest(alice.getId(), "BBBB3333"))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friendship_already_exists");
            });
  }

  @Test
  void sendRequest_and_acceptRequest_lockBothUsersInDeterministicUuidOrderBeforeCapacityCheck() {
    UUID smallerId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    UUID largerId = UUID.fromString("22222222-2222-2222-2222-222222222222");
    User requester = user("req@secret.pl", "Req", "User", "RRRR2222");
    requester.setId(largerId);
    User addressee = user("add@secret.pl", "Add", "User", "AAAA3333");
    addressee.setId(smallerId);

    when(userRepository.findById(largerId)).thenReturn(Optional.of(requester));
    when(userRepository.findByFriendCode("AAAA3333")).thenReturn(Optional.of(addressee));
    when(friendshipRepository.findBetweenUsers(largerId, smallerId)).thenReturn(Optional.empty());
    when(friendshipRepository.countAcceptedForUser(largerId)).thenReturn(0L);
    when(friendshipRepository.countAcceptedForUser(smallerId)).thenReturn(0L);
    when(friendshipRepository.countByRequesterIdAndStatus(largerId, FriendshipStatus.PENDING))
        .thenReturn(0L);
    when(friendshipRepository.save(any(Friendship.class)))
        .thenAnswer(
            inv -> {
              Friendship f = inv.getArgument(0);
              f.setId(UUID.randomUUID());
              return f;
            });

    friendService.sendRequest(largerId, "AAAA3333");

    InOrder sendOrder = inOrder(userRepository, friendshipRepository);
    sendOrder.verify(userRepository).findByIdForUpdate(smallerId);
    sendOrder.verify(userRepository).findByIdForUpdate(largerId);
    sendOrder.verify(friendshipRepository).countAcceptedForUser(largerId);

    Friendship pending = friendship(largerId, smallerId, FriendshipStatus.PENDING);
    when(friendshipRepository.findById(pending.getId())).thenReturn(Optional.of(pending));
    when(friendshipRepository.countAcceptedForUser(largerId)).thenReturn(50L);

    assertThatThrownBy(() -> friendService.acceptRequest(smallerId, pending.getId()))
        .isInstanceOf(ResponseStatusException.class)
        .satisfies(
            ex -> {
              ResponseStatusException rse = (ResponseStatusException) ex;
              assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(rse.getReason()).isEqualTo("error.friend_limit_reached");
            });

    InOrder acceptOrder = inOrder(userRepository, friendshipRepository);
    acceptOrder.verify(userRepository).findByIdForUpdate(smallerId);
    acceptOrder.verify(userRepository).findByIdForUpdate(largerId);
    acceptOrder.verify(friendshipRepository).countAcceptedForUser(largerId);
    verify(friendshipRepository, never()).save(pending);
  }

  @Test
  void updateLeaderboardPortfolio_commitsOptInBeforeSnapshotRefreshAndSurvivesSnapshotFailure() {
    RecordingTransactionManager txManager = new RecordingTransactionManager();
    FriendService txAwareService =
        new FriendService(
            userRepository,
            friendshipRepository,
            portfolioService,
            snapshotService,
            new FriendCodeGenerator(),
            txManager);

    User alice = user("alice@secret.pl", "Alice", "Smith", "AAAA2222");
    UUID portfolioId = UUID.randomUUID();
    Portfolio portfolio = new Portfolio();
    portfolio.setId(portfolioId);
    portfolio.setUserId(alice.getId());
    portfolio.setBaseCurrency(Currency.PLN);

    when(userRepository.findById(alice.getId())).thenReturn(Optional.of(alice));
    when(portfolioService.validateAndGetPortfolioEntity(alice.getId(), portfolioId))
        .thenReturn(portfolio);
    when(userRepository.save(alice)).thenReturn(alice);
    when(friendshipRepository.findAllAcceptedForUser(alice.getId())).thenReturn(List.of());

    AtomicBoolean txActiveDuringRefresh = new AtomicBoolean(true);
    doAnswer(
            inv -> {
              txActiveDuringRefresh.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              throw new DataIntegrityViolationException("snapshot upsert failed");
            })
        .when(snapshotService)
        .refreshPortfolio(portfolioId, Set.of(Currency.PLN));

    LeaderboardPortfolioResponse response =
        txAwareService.updateLeaderboardPortfolio(alice.getId(), portfolioId);

    assertThat(response.portfolioId()).isEqualTo(portfolioId);
    assertThat(alice.getLeaderboardPortfolioId()).isEqualTo(portfolioId);
    assertThat(txActiveDuringRefresh.get()).isFalse();
    assertThat(txManager.events)
        .containsExactly(
            new RecordingTransactionManager.TxEvent(
                TransactionDefinition.PROPAGATION_REQUIRED, false, "COMMIT"));
  }

  private static User user(String email, String firstName, String lastName, String friendCode) {
    User user = new User(email, "hash", firstName, lastName, Role.USER, Currency.PLN);
    user.setId(UUID.randomUUID());
    user.setFriendCode(friendCode);
    return user;
  }

  private static Friendship friendship(UUID requesterId, UUID addresseeId, FriendshipStatus status) {
    Friendship friendship = new Friendship();
    friendship.setId(UUID.randomUUID());
    friendship.setRequesterId(requesterId);
    friendship.setAddresseeId(addresseeId);
    friendship.setStatus(status);
    friendship.setCreatedAt(LocalDateTime.of(2026, 4, 10, 12, 0));
    return friendship;
  }
}
