package com.jizza.engine.persistence.repository;

import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.NotificationStatus;
import com.jizza.engine.persistence.entity.NotificationEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

  List<NotificationEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

  List<NotificationEntity> findByUserIdAndStatusOrderByCreatedAtDesc(UUID userId, NotificationStatus status);

  List<NotificationEntity> findByRunId(UUID runId);

  boolean existsByUserIdAndSourceAgentIdAndKindAndBodyAndCreatedAtAfter(
      UUID userId, UUID sourceAgentId, NotificationKind kind, String body, Instant since);

  /** Unread, unfiled notes of one kind raised since a time, newest first: what a repeat can join. */
  @Query("""
      select n from NotificationEntity n
      where n.userId = :userId and n.kind = :kind
        and n.status = com.jizza.engine.api.enums.NotificationStatus.UNREAD
        and n.archivedAt is null and n.createdAt > :since
      order by n.createdAt desc
      """)
  List<NotificationEntity> findOpenOfKindSince(@Param("userId") UUID userId,
                                               @Param("kind") NotificationKind kind,
                                               @Param("since") Instant since);

  /** Blocking items that are still open — the input to reminders, escalation and auto-cancel. */
  @Query("""
      select n from NotificationEntity n
      where n.status in (com.jizza.engine.api.enums.NotificationStatus.UNREAD,
                         com.jizza.engine.api.enums.NotificationStatus.READ)
        and n.kind <> com.jizza.engine.api.enums.NotificationKind.INFO
        and n.expiresAt is not null and n.expiresAt <= :horizon
      """)
  List<NotificationEntity> findOpenBlockingDueBy(@Param("horizon") Instant horizon);
}
