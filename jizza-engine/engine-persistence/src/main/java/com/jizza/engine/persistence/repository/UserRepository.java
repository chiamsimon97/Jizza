package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.UserEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {
  Optional<UserEntity> findByEmailIgnoreCase(String email);
  boolean existsByEmailIgnoreCase(String email);

  /**
   * Records an authenticator time step as used, only if it is later than the last one: 1 when this
   * caller's code counts, 0 when another request already spent this step (or a later one).
   */
  @Modifying
  @Query("update UserEntity u set u.mfaLastStep = :step where u.id = :id "
      + "and (u.mfaLastStep is null or u.mfaLastStep < :step)")
  int advanceMfaStep(@Param("id") UUID id, @Param("step") long step);

  /** Forgets the last used step, for a new authenticator whose steps start afresh. */
  @Modifying
  @Query("update UserEntity u set u.mfaLastStep = null where u.id = :id")
  int clearMfaStep(@Param("id") UUID id);
}
