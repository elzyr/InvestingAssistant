package pl.investassist.social.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.enums.LeaderboardStatus;

@Entity
@Table(name = "leaderboard_snapshot")
@IdClass(LeaderboardSnapshot.Key.class)
public class LeaderboardSnapshot {

  @Id
  @Column(name = "portfolio_id", nullable = false)
  private UUID portfolioId;

  @Id
  @Enumerated(EnumType.STRING)
  @Column(name = "target_currency", nullable = false, length = 10)
  private Currency targetCurrency;

  @Id
  @Enumerated(EnumType.STRING)
  @Column(name = "timeframe", nullable = false, length = 16)
  private Timeframe timeframe;

  @Column(name = "snapshot_date", nullable = false)
  private LocalDate snapshotDate;

  @Column(name = "twr_pct", precision = 12, scale = 2)
  private BigDecimal twrPct;

  @Column(name = "portfolio_start_date")
  private LocalDate portfolioStartDate;

  @Column(name = "partial_period", nullable = false)
  private boolean partialPeriod;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private LeaderboardStatus status;

  @Column(name = "computed_at", nullable = false)
  private LocalDateTime computedAt;

  public LeaderboardSnapshot() {}

  public UUID getPortfolioId() {
    return portfolioId;
  }

  public void setPortfolioId(UUID portfolioId) {
    this.portfolioId = portfolioId;
  }

  public Currency getTargetCurrency() {
    return targetCurrency;
  }

  public void setTargetCurrency(Currency targetCurrency) {
    this.targetCurrency = targetCurrency;
  }

  public Timeframe getTimeframe() {
    return timeframe;
  }

  public void setTimeframe(Timeframe timeframe) {
    this.timeframe = timeframe;
  }

  public LocalDate getSnapshotDate() {
    return snapshotDate;
  }

  public void setSnapshotDate(LocalDate snapshotDate) {
    this.snapshotDate = snapshotDate;
  }

  public BigDecimal getTwrPct() {
    return twrPct;
  }

  public void setTwrPct(BigDecimal twrPct) {
    this.twrPct = twrPct;
  }

  public LocalDate getPortfolioStartDate() {
    return portfolioStartDate;
  }

  public void setPortfolioStartDate(LocalDate portfolioStartDate) {
    this.portfolioStartDate = portfolioStartDate;
  }

  public boolean isPartialPeriod() {
    return partialPeriod;
  }

  public void setPartialPeriod(boolean partialPeriod) {
    this.partialPeriod = partialPeriod;
  }

  public LeaderboardStatus getStatus() {
    return status;
  }

  public void setStatus(LeaderboardStatus status) {
    this.status = status;
  }

  public LocalDateTime getComputedAt() {
    return computedAt;
  }

  public void setComputedAt(LocalDateTime computedAt) {
    this.computedAt = computedAt;
  }

  public static class Key implements Serializable {
    private UUID portfolioId;
    private Currency targetCurrency;
    private Timeframe timeframe;

    public Key() {}

    public Key(UUID portfolioId, Currency targetCurrency, Timeframe timeframe) {
      this.portfolioId = portfolioId;
      this.targetCurrency = targetCurrency;
      this.timeframe = timeframe;
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) return true;
      if (!(o instanceof Key key)) return false;
      return Objects.equals(portfolioId, key.portfolioId)
          && targetCurrency == key.targetCurrency
          && timeframe == key.timeframe;
    }

    @Override
    public int hashCode() {
      return Objects.hash(portfolioId, targetCurrency, timeframe);
    }
  }
}
