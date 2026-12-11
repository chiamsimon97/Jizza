package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.DevicePairingEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DevicePairingRepository extends JpaRepository<DevicePairingEntity, UUID> {
  Optional<DevicePairingEntity> findByCodeHash(String codeHash);

  /**
   * Marks the pairing used, only if it still is unused and unexpired. Returns 1 for the one caller
   * that wins, 0 for any other, so two enrolls racing with one code cannot both succeed (JZ-40).
   */
  @Modifying(flushAutomatically = true)
  @Query("update DevicePairingEntity p set p.usedAt = :now where p.id = :id"
      + " and p.usedAt is null and p.expiresAt > :now")
  int redeem(@Param("id") UUID id, @Param("now") Instant now);
}
