package pl.investassist.social.dto;

import java.util.UUID;
import pl.investassist.social.enums.FriendshipStatus;

public record FriendRequestActionResponse(UUID friendshipId, FriendshipStatus status) {}
