package pl.investassist.auth.repository;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pl.investassist.auth.entity.InviteCode;

@Repository
public interface InviteCodeRepository extends JpaRepository<InviteCode, UUID> {

  boolean existsByCodeAndUsedAtIsNull(String code);

  @Modifying
  @Query(
      "UPDATE InviteCode i SET i.usedAt = :usedAt, i.usedByUserId = :userId "
          + "WHERE i.code = :code AND i.usedAt IS NULL")
  int consumeCode(
      @Param("code") String code,
      @Param("userId") UUID userId,
      @Param("usedAt") LocalDateTime usedAt);
}
