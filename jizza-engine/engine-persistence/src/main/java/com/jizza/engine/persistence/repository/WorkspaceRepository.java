package com.jizza.engine.persistence.repository;

import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.persistence.entity.WorkspaceEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkspaceRepository extends JpaRepository<WorkspaceEntity, UUID> {
  Optional<WorkspaceEntity> findFirstByCreatedByUserIdAndType(UUID userId, WorkspaceType type);

  /**
   * Accounts of {@code type} ('organization' or 'family') where the person is the active owner,
   * oldest first. The Public organization is the platform's, not its owner's, so it is left out.
   */
  @Query(value = "select w.id from workspaces w join workspace_members m on m.workspace_id = w.id"
      + " where m.user_id = :userId and m.role = 'owner' and m.status = 'active'"
      + " and w.type = :type and not w.platform_public order by w.created_at, w.id",
      nativeQuery = true)
  List<UUID> findOwnedIds(@Param("userId") UUID userId, @Param("type") String type);

  /** Counts the account against its owner (V109). Never for the Public organization. */
  @Modifying
  @Query(value = "update workspaces set ownership_claim_user_id = :userId"
      + " where id = :id and not platform_public", nativeQuery = true)
  int claimOwnership(@Param("id") UUID id, @Param("userId") UUID userId);

  /**
   * After someone hands an account over: if they still own another of that type that counts
   * against nobody (one they owned before the one-per-owner rule), it now counts against them.
   */
  @Modifying
  @Query(value = "update workspaces set ownership_claim_user_id = :userId where id = ("
      + " select w.id from workspaces w join workspace_members m on m.workspace_id = w.id"
      + " where m.user_id = :userId and m.role = 'owner' and w.type = :type"
      + " and not w.platform_public and w.ownership_claim_user_id is null"
      + " order by w.created_at, w.id limit 1)"
      + " and not exists (select 1 from workspaces c where c.ownership_claim_user_id = :userId"
      + " and c.type = :type)", nativeQuery = true)
  int reclaimRemaining(@Param("userId") UUID userId, @Param("type") String type);
}
