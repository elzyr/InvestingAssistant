package pl.investassist.social.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import pl.investassist.social.enums.LeaderboardStatus;

public record LeaderboardEntryDto(
    Integer rank,
    UUID userId,
    String displayName,
    boolean self,
    BigDecimal twrPct,
    LocalDate portfolioStartDate,
    boolean partialPeriod,
    LeaderboardStatus status) {}
