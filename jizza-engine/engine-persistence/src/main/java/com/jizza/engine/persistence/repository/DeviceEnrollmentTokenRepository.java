package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.DeviceEnrollmentTokenEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceEnrollmentTokenRepository
    extends JpaRepository<DeviceEnrollmentTokenEntity, UUID> {
  Optional<DeviceEnrollmentTokenEntity> findByTokenHash(String tokenHash);

  /**
   * Uses up one of the token's enrollments, only if it has one left and is neither revoked nor
   * expired. Returns 1 when it took one, 0 otherwise, so concurrent enrolls cannot overspend it.
   */
  @Modifying(flushAutomatically = true)
  @Query("update DeviceEnrollmentTokenEntity t set t.usesLeft = t.usesLeft - 1 where t.id = :id"
      + " and t.usesLeft > 0 and t.revokedAt is null and t.expiresAt > :now")
  int useOnce(@Param("id") UUID id, @Param("now") Instant now);
  List<DeviceEnrollmentTokenEntity> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
