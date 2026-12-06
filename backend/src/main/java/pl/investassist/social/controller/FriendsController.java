package pl.investassist.social.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.dto.FriendCodeResponse;
import pl.investassist.social.dto.FriendDto;
import pl.investassist.social.dto.FriendRequestActionResponse;
import pl.investassist.social.dto.FriendsOverviewResponse;
import pl.investassist.social.dto.LeaderboardPortfolioResponse;
import pl.investassist.social.dto.LeaderboardResponse;
import pl.investassist.social.dto.SendFriendRequest;
import pl.investassist.social.dto.UpdateLeaderboardPortfolioRequest;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.service.FriendService;
import pl.investassist.social.service.LeaderboardQueryService;

@RestController
@RequestMapping("/api/friends")
public class FriendsController {

  private final FriendService friendService;
  private final LeaderboardQueryService leaderboardQueryService;

  public FriendsController(
      FriendService friendService, LeaderboardQueryService leaderboardQueryService) {
    this.friendService = friendService;
    this.leaderboardQueryService = leaderboardQueryService;
  }

  @GetMapping("/leaderboard")
  public LeaderboardResponse getLeaderboard(
      @RequestHeader("X-User-Id") UUID userId,
      @RequestParam(required = false) String timeframe) {
    return leaderboardQueryService.getLeaderboard(userId, Timeframe.fromParam(timeframe));
  }

  @GetMapping
  public FriendsOverviewResponse getOverview(@RequestHeader("X-User-Id") UUID userId) {
    return friendService.getOverview(userId);
  }

  @PostMapping("/requests")
  public ResponseEntity<FriendRequestActionResponse> sendRequest(
      @RequestHeader("X-User-Id") UUID userId, @Valid @RequestBody SendFriendRequest request) {
    FriendRequestActionResponse response = friendService.sendRequest(userId, request.friendCode());
    HttpStatus status =
        response.status() == FriendshipStatus.ACCEPTED ? HttpStatus.OK : HttpStatus.CREATED;
    return ResponseEntity.status(status).body(response);
  }

  @PostMapping("/requests/{friendshipId}/accept")
  public FriendDto acceptRequest(
      @RequestHeader("X-User-Id") UUID userId, @PathVariable UUID friendshipId) {
    return friendService.acceptRequest(userId, friendshipId);
  }

  @PostMapping("/requests/{friendshipId}/reject")
  public ResponseEntity<Void> rejectRequest(
      @RequestHeader("X-User-Id") UUID userId, @PathVariable UUID friendshipId) {
    friendService.rejectRequest(userId, friendshipId);
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/requests/{friendshipId}")
  public ResponseEntity<Void> cancelRequest(
      @RequestHeader("X-User-Id") UUID userId, @PathVariable UUID friendshipId) {
    friendService.cancelRequest(userId, friendshipId);
    return ResponseEntity.noContent().build();
  }

  @DeleteMapping("/{friendshipId}")
  public ResponseEntity<Void> removeFriend(
      @RequestHeader("X-User-Id") UUID userId, @PathVariable UUID friendshipId) {
    friendService.removeFriend(userId, friendshipId);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/code/regenerate")
  public FriendCodeResponse regenerateCode(@RequestHeader("X-User-Id") UUID userId) {
    return friendService.regenerateCode(userId);
  }

  @PutMapping("/settings/portfolio")
  public LeaderboardPortfolioResponse updateLeaderboardPortfolio(
      @RequestHeader("X-User-Id") UUID userId,
      @RequestBody UpdateLeaderboardPortfolioRequest request) {
    return friendService.updateLeaderboardPortfolio(
        userId, request != null ? request.portfolioId() : null);
  }
}
