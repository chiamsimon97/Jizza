package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.SessionEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SessionRepository extends JpaRepository<SessionEntity, UUID> {

  List<SessionEntity> findByUserIdOrderByIssuedAtDesc(UUID userId);

  @Modifying
  @Query("update SessionEntity s set s.revoked = true where s.userId = :userId")
  int revokeAllForUser(@Param("userId") UUID userId);

  java.util.Optional<SessionEntity> findByTokenHash(String tokenHash);

  @Modifying
  @Query("update SessionEntity s set s.revoked = true where s.userId = :userId and s.id <> :keep")
  int revokeAllForUserExcept(@Param("userId") UUID userId, @Param("keep") UUID keep);

  /** Moves a person's sessions out of a workspace they no longer belong to. */
  @Modifying
  @Query("update SessionEntity s set s.activeWorkspaceId = :fallback "
      + "where s.userId = :userId and s.activeWorkspaceId = :workspaceId")
  int moveOffWorkspace(@Param("userId") UUID userId, @Param("workspaceId") UUID workspaceId,
                       @Param("fallback") UUID fallback);

  /**
   * Slides the idle window without writing the whole row. A full save from the per-request touch
   * could overwrite what a concurrent request just changed on the same session (a step-up window,
   * a revocation), so the touch writes only its own two columns.
   */
  @Modifying
  @Query("update SessionEntity s set s.lastSeenAt = :now, s.idleExpiresAt = :idleExpiresAt "
      + "where s.id = :id")
  int touch(@Param("id") UUID id, @Param("now") Instant now,
            @Param("idleExpiresAt") Instant idleExpiresAt);

  /** Opens a step-up window, writing only its columns (a whole-row save could undo a revocation). */
  @Modifying
  @Query("update SessionEntity s set s.stepUpAt = :at, s.stepUpUntil = :until, "
      + "s.stepUpFailures = 0 where s.id = :id")
  int markStepUp(@Param("id") UUID id, @Param("at") Instant at, @Param("until") Instant until);

  /** Counts one wrong step-up answer in the database itself, so concurrent ones all count. */
  @Modifying
  @Query("update SessionEntity s set s.stepUpFailures = s.stepUpFailures + 1 where s.id = :id")
  int addStepUpFailure(@Param("id") UUID id);

  @Query("select s.stepUpFailures from SessionEntity s where s.id = :id")
  Integer stepUpFailures(@Param("id") UUID id);

  @Modifying
  @Query("update SessionEntity s set s.revoked = true where s.id = :id")
  int revokeOne(@Param("id") UUID id);

  @Modifying
  @Query("update SessionEntity s set s.mfaSatisfied = true where s.id = :id")
  int markMfaSatisfied(@Param("id") UUID id);

  @Modifying
  @Query("delete from SessionEntity s where s.absoluteExpiresAt < :cutoff")
  int deleteExpired(@Param("cutoff") Instant cutoff);
}
