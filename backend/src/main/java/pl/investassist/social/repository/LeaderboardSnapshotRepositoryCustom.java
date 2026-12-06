package pl.investassist.social.repository;

import java.util.List;
import pl.investassist.social.entity.LeaderboardSnapshot;

public interface LeaderboardSnapshotRepositoryCustom {

  <S extends LeaderboardSnapshot> List<S> saveAll(Iterable<S> entities);
}
