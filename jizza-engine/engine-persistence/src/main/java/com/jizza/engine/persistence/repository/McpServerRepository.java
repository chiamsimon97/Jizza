package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.McpServerEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface McpServerRepository extends JpaRepository<McpServerEntity, UUID> {
  List<McpServerEntity> findByWorkspaceIdOrderByNameAsc(UUID workspaceId);
  List<McpServerEntity> findByUserIdOrderByNameAsc(UUID userId);
  Optional<McpServerEntity> findByOauthState(String state);

  /** Spends a sign-in state only if nobody else has: 1 for the callback that won, 0 for a replay. */
  @Modifying
  @Query("update McpServerEntity s set s.oauthState = null where s.id = :id and s.oauthState = :state")
  int claimOauthState(@Param("id") UUID id, @Param("state") String state);
  boolean existsByUserIdAndSlug(UUID userId, String slug);
}
