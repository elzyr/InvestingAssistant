package pl.investassist.portfolio.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;

public record LeaderboardPortfolioMetric(
    BigDecimal twrPct,
    LocalDate portfolioStartDate,
    boolean partialPeriod,
    Status status) {

  public enum Status {
    RANKED,
    EMPTY,
    DEGRADED
  }
}
