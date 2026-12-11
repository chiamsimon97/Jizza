package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.PasswordResetTokenEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, UUID> {
  Optional<PasswordResetTokenEntity> findByTokenHash(String tokenHash);

  /** Spends the token only if nobody else has: 1 for the caller that won, 0 for any other. */
  @Modifying
  @Query("update PasswordResetTokenEntity t set t.used = true where t.id = :id and t.used = false")
  int markUsed(@Param("id") UUID id);

  /** Retires every unused token of a person, after a password change or a newer reset. */
  @Modifying
  @Query("update PasswordResetTokenEntity t set t.used = true "
      + "where t.userId = :userId and t.used = false")
  int invalidateAllForUser(@Param("userId") UUID userId);
}
