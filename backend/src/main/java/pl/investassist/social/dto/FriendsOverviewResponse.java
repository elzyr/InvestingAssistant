package pl.investassist.social.dto;

import java.util.List;
import java.util.UUID;

public record FriendsOverviewResponse(
    String myFriendCode,
    UUID myLeaderboardPortfolioId,
    List<FriendDto> friends,
    List<FriendRequestDto> incomingRequests,
    List<FriendRequestDto> outgoingRequests) {}
