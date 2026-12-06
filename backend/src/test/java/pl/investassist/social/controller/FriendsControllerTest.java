package pl.investassist.social.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.common.exception.GlobalExceptionHandler;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.dto.FriendCodeResponse;
import pl.investassist.social.dto.FriendDto;
import pl.investassist.social.dto.FriendRequestActionResponse;
import pl.investassist.social.dto.FriendRequestDto;
import pl.investassist.social.dto.FriendsOverviewResponse;
import pl.investassist.social.dto.LeaderboardEntryDto;
import pl.investassist.social.dto.LeaderboardPortfolioResponse;
import pl.investassist.social.dto.LeaderboardResponse;
import pl.investassist.social.enums.FriendshipStatus;
import pl.investassist.social.enums.LeaderboardStatus;
import pl.investassist.social.service.FriendService;
import pl.investassist.social.service.LeaderboardQueryService;

@ExtendWith(MockitoExtension.class)
class FriendsControllerTest {

  @Mock private FriendService friendService;
  @Mock private LeaderboardQueryService leaderboardQueryService;

  private MockMvc mockMvc;
  private UUID userId;

  @BeforeEach
  void setUp() {
    FriendsController controller = new FriendsController(friendService, leaderboardQueryService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler(new StaticMessageSource()))
            .build();
    userId = UUID.randomUUID();
  }

  @Test
  void getLeaderboard_defaultsToYtdAndParsesExplicitTimeframe() throws Exception {
    UUID portfolioId = UUID.randomUUID();
    LeaderboardResponse response =
        new LeaderboardResponse(
            Timeframe.YTD,
            "PLN",
            LocalDate.of(2026, 4, 15),
            portfolioId,
            List.of(
                new LeaderboardEntryDto(
                    1,
                    userId,
                    "Jan Kowalski",
                    true,
                    new BigDecimal("12.50"),
                    LocalDate.of(2026, 1, 10),
                    true,
                    LeaderboardStatus.RANKED)));
    when(leaderboardQueryService.getLeaderboard(userId, Timeframe.YTD)).thenReturn(response);

    mockMvc
        .perform(get("/api/friends/leaderboard").header("X-User-Id", userId.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.timeframe").value("YTD"))
        .andExpect(jsonPath("$.targetCurrency").value("PLN"))
        .andExpect(jsonPath("$.entries[0].rank").value(1))
        .andExpect(jsonPath("$.entries[0].twrPct").value(12.5));

    LeaderboardResponse oneMonthResponse =
        new LeaderboardResponse(
            Timeframe.ONE_MONTH,
            "PLN",
            LocalDate.of(2026, 4, 15),
            portfolioId,
            response.entries());
    when(leaderboardQueryService.getLeaderboard(userId, Timeframe.ONE_MONTH))
        .thenReturn(oneMonthResponse);
    mockMvc
        .perform(
            get("/api/friends/leaderboard")
                .header("X-User-Id", userId.toString())
                .param("timeframe", "1M"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.timeframe").value("1M"));
    verify(leaderboardQueryService).getLeaderboard(userId, Timeframe.ONE_MONTH);
  }

  @Test
  void getLeaderboard_rejectsInvalidTimeframeWith400() throws Exception {
    mockMvc
        .perform(
            get("/api/friends/leaderboard")
                .header("X-User-Id", userId.toString())
                .param("timeframe", "INVALID"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void getOverview_returnsFriendsAndRequests() throws Exception {
    UUID friendshipId = UUID.randomUUID();
    FriendsOverviewResponse overview =
        new FriendsOverviewResponse(
            "ABCD2345",
            null,
            List.of(new FriendDto(friendshipId, UUID.randomUUID(), "Anna Nowak", false)),
            List.of(
                new FriendRequestDto(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    "Piotr Zielinski",
                    LocalDateTime.of(2026, 4, 14, 10, 0))),
            List.of());
    when(friendService.getOverview(userId)).thenReturn(overview);

    mockMvc
        .perform(get("/api/friends").header("X-User-Id", userId.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myFriendCode").value("ABCD2345"))
        .andExpect(jsonPath("$.friends[0].displayName").value("Anna Nowak"))
        .andExpect(jsonPath("$.friends[0].sharingPortfolio").value(false))
        .andExpect(jsonPath("$.incomingRequests[0].displayName").value("Piotr Zielinski"));
  }

  @Test
  void sendRequest_returns201WhenPendingAnd200WhenAutoAccepted() throws Exception {
    UUID pendingId = UUID.randomUUID();
    when(friendService.sendRequest(userId, "BBBB3333"))
        .thenReturn(new FriendRequestActionResponse(pendingId, FriendshipStatus.PENDING));

    mockMvc
        .perform(
            post("/api/friends/requests")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"friendCode\":\"BBBB3333\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.friendshipId").value(pendingId.toString()))
        .andExpect(jsonPath("$.status").value("PENDING"));

    UUID acceptedId = UUID.randomUUID();
    when(friendService.sendRequest(userId, "CCCC4444"))
        .thenReturn(new FriendRequestActionResponse(acceptedId, FriendshipStatus.ACCEPTED));

    mockMvc
        .perform(
            post("/api/friends/requests")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"friendCode\":\"CCCC4444\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
  }

  @Test
  void sendRequest_validatesInputAndPropagatesErrorStatuses() throws Exception {
    mockMvc
        .perform(
            post("/api/friends/requests")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"friendCode\":\"   \"}"))
        .andExpect(status().isBadRequest());

    when(friendService.sendRequest(userId, "ZZZZ9999"))
        .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "error.invalid_friend_code"));

    mockMvc
        .perform(
            post("/api/friends/requests")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"friendCode\":\"ZZZZ9999\"}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void acceptRejectCancelRemoveRegenerateAndPortfolioSettings_returnExpectedContracts()
      throws Exception {
    UUID friendshipId = UUID.randomUUID();
    when(friendService.acceptRequest(userId, friendshipId))
        .thenReturn(new FriendDto(friendshipId, UUID.randomUUID(), "Anna Nowak", true));

    mockMvc
        .perform(
            post("/api/friends/requests/{id}/accept", friendshipId)
                .header("X-User-Id", userId.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sharingPortfolio").value(true));

    mockMvc
        .perform(
            post("/api/friends/requests/{id}/reject", friendshipId)
                .header("X-User-Id", userId.toString()))
        .andExpect(status().isNoContent());
    verify(friendService).rejectRequest(userId, friendshipId);

    mockMvc
        .perform(
            delete("/api/friends/requests/{id}", friendshipId)
                .header("X-User-Id", userId.toString()))
        .andExpect(status().isNoContent());
    verify(friendService).cancelRequest(userId, friendshipId);

    mockMvc
        .perform(delete("/api/friends/{id}", friendshipId).header("X-User-Id", userId.toString()))
        .andExpect(status().isNoContent());
    verify(friendService).removeFriend(userId, friendshipId);

    when(friendService.regenerateCode(userId)).thenReturn(new FriendCodeResponse("NEWC2345"));
    mockMvc
        .perform(post("/api/friends/code/regenerate").header("X-User-Id", userId.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.friendCode").value("NEWC2345"));

    UUID portfolioId = UUID.randomUUID();
    when(friendService.updateLeaderboardPortfolio(userId, portfolioId))
        .thenReturn(new LeaderboardPortfolioResponse(portfolioId));
    mockMvc
        .perform(
            put("/api/friends/settings/portfolio")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"portfolioId\":\"" + portfolioId + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.portfolioId").value(portfolioId.toString()));

    when(friendService.updateLeaderboardPortfolio(userId, null))
        .thenReturn(new LeaderboardPortfolioResponse(null));
    mockMvc
        .perform(
            put("/api/friends/settings/portfolio")
                .header("X-User-Id", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"portfolioId\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.portfolioId").doesNotExist());
  }
}
