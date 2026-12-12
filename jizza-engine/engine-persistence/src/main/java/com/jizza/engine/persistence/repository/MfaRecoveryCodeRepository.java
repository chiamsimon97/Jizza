package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.MfaRecoveryCodeEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MfaRecoveryCodeRepository extends JpaRepository<MfaRecoveryCodeEntity, UUID> {

  Optional<MfaRecoveryCodeEntity> findByUserIdAndCodeHashAndUsedAtIsNull(UUID userId, String codeHash);

  long countByUserIdAndUsedAtIsNull(UUID userId);

  /** Spends the code only if nobody else has: 1 for the caller that won, 0 for any other. */
  @Modifying
  @Query("update MfaRecoveryCodeEntity c set c.usedAt = :now where c.id = :id and c.usedAt is null")
  int markUsed(@Param("id") UUID id, @Param("now") java.time.Instant now);

  @Modifying
  @Query("delete from MfaRecoveryCodeEntity c where c.userId = :userId")
  int deleteAllForUser(@Param("userId") UUID userId);
}
