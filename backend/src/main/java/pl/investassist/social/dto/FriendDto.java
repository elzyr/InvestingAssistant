package pl.investassist.social.dto;

import java.util.UUID;

public record FriendDto(
    UUID friendshipId, UUID userId, String displayName, boolean sharingPortfolio) {}
