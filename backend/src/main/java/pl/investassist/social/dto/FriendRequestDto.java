package pl.investassist.social.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record FriendRequestDto(
    UUID friendshipId, UUID userId, String displayName, LocalDateTime createdAt) {}
