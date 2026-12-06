package pl.investassist.social.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;
import pl.investassist.social.entity.LeaderboardSnapshot;

@Repository
public class LeaderboardSnapshotRepositoryImpl implements LeaderboardSnapshotRepositoryCustom {

  private static final String UPSERT_SQL =
      """
      INSERT INTO leaderboard_snapshot (
          portfolio_id, target_currency, timeframe, snapshot_date,
          twr_pct, portfolio_start_date, partial_period, status, computed_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT (portfolio_id, target_currency, timeframe) DO UPDATE SET
          snapshot_date = EXCLUDED.snapshot_date,
          twr_pct = EXCLUDED.twr_pct,
          portfolio_start_date = EXCLUDED.portfolio_start_date,
          partial_period = EXCLUDED.partial_period,
          status = EXCLUDED.status,
          computed_at = EXCLUDED.computed_at
      """;

  @PersistenceContext private EntityManager entityManager;

  @Override
  public <S extends LeaderboardSnapshot> List<S> saveAll(Iterable<S> entities) {
    List<S> rows = new ArrayList<>();
    for (S entity : entities) {
      if (entity != null) {
        rows.add(entity);
      }
    }
    if (rows.isEmpty()) {
      return List.of();
    }

    rows.sort(
        Comparator.comparing(LeaderboardSnapshot::getPortfolioId)
            .thenComparing(s -> s.getTargetCurrency().name())
            .thenComparing(s -> s.getTimeframe().name()));

    entityManager
        .unwrap(Session.class)
        .doWork(
            connection -> {
              try (PreparedStatement ps = connection.prepareStatement(UPSERT_SQL)) {
                for (S row : rows) {
                  ps.setObject(1, row.getPortfolioId());
                  ps.setString(2, row.getTargetCurrency().name());
                  ps.setString(3, row.getTimeframe().name());
                  ps.setDate(4, Date.valueOf(row.getSnapshotDate()));
                  if (row.getTwrPct() != null) {
                    ps.setBigDecimal(5, row.getTwrPct());
                  } else {
                    ps.setNull(5, Types.NUMERIC);
                  }
                  if (row.getPortfolioStartDate() != null) {
                    ps.setDate(6, Date.valueOf(row.getPortfolioStartDate()));
                  } else {
                    ps.setNull(6, Types.DATE);
                  }
                  ps.setBoolean(7, row.isPartialPeriod());
                  ps.setString(8, row.getStatus().name());
                  ps.setTimestamp(9, Timestamp.valueOf(row.getComputedAt()));
                  ps.addBatch();
                }
                ps.executeBatch();
              }
            });

    return rows;
  }
}
