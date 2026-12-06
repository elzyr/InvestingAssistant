package pl.investassist.social.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LeaderboardRefreshJob {

  private final LeaderboardSnapshotService snapshotService;

  public LeaderboardRefreshJob(LeaderboardSnapshotService snapshotService) {
    this.snapshotService = snapshotService;
  }

  @Scheduled(cron = "${app.leaderboard.refresh-cron:0 0 1 * * *}", zone = "Europe/Warsaw")
  public void refreshDailyLeaderboard() {
    snapshotService.refreshAllActivePortfolios();
  }
}
