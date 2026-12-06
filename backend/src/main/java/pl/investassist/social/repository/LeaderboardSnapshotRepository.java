package pl.investassist.social.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.valuation.Timeframe;
import pl.investassist.social.entity.LeaderboardSnapshot;

@Repository
public interface LeaderboardSnapshotRepository
    extends JpaRepository<LeaderboardSnapshot, LeaderboardSnapshot.Key>,
        LeaderboardSnapshotRepositoryCustom {

  List<LeaderboardSnapshot> findAllByPortfolioIdInAndTargetCurrencyAndTimeframe(
      Collection<UUID> portfolioIds, Currency targetCurrency, Timeframe timeframe);

  List<LeaderboardSnapshot> findAllByPortfolioIdAndTargetCurrencyIn(
      UUID portfolioId, Collection<Currency> targetCurrencies);

  List<LeaderboardSnapshot> findAllByPortfolioIdAndTargetCurrency(
      UUID portfolioId, Currency targetCurrency);
}
