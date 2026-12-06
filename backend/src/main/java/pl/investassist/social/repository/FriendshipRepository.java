package pl.investassist.social.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pl.investassist.social.entity.Friendship;
import pl.investassist.social.enums.FriendshipStatus;

@Repository
public interface FriendshipRepository extends JpaRepository<Friendship, UUID> {

  @Query(
      "SELECT f FROM Friendship f "
          + "WHERE (f.requesterId = :userA AND f.addresseeId = :userB) "
          + "OR (f.requesterId = :userB AND f.addresseeId = :userA)")
  Optional<Friendship> findBetweenUsers(@Param("userA") UUID userA, @Param("userB") UUID userB);

  @Query(
      "SELECT COUNT(f) FROM Friendship f "
          + "WHERE f.status = pl.investassist.social.enums.FriendshipStatus.ACCEPTED "
          + "AND (f.requesterId = :userId OR f.addresseeId = :userId)")
  long countAcceptedForUser(@Param("userId") UUID userId);

  long countByRequesterIdAndStatus(UUID requesterId, FriendshipStatus status);

  @Query(
      "SELECT f FROM Friendship f "
          + "WHERE f.status = pl.investassist.social.enums.FriendshipStatus.ACCEPTED "
          + "AND (f.requesterId = :userId OR f.addresseeId = :userId)")
  List<Friendship> findAllAcceptedForUser(@Param("userId") UUID userId);

  @Query(
      "SELECT f FROM Friendship f "
          + "WHERE f.requesterId = :userId OR f.addresseeId = :userId "
          + "ORDER BY f.createdAt DESC")
  List<Friendship> findAllForUser(@Param("userId") UUID userId);
}
