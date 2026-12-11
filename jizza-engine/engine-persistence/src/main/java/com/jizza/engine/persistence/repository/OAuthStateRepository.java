package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.OAuthStateEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OAuthStateRepository extends JpaRepository<OAuthStateEntity, UUID> {

  Optional<OAuthStateEntity> findByState(String state);

  /** Spends the state only if nobody else has: 1 for the callback that won, 0 for a replay. */
  @Modifying
  @Query("update OAuthStateEntity s set s.used = true where s.id = :id and s.used = false")
  int markUsed(@Param("id") UUID id);

  @Modifying
  @Query("delete from OAuthStateEntity s where s.expiresAt < :cutoff")
  int deleteExpired(@Param("cutoff") Instant cutoff);
}
