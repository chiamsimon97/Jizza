package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.ServiceTriggerEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceTriggerRepository extends JpaRepository<ServiceTriggerEntity, UUID> {
  List<ServiceTriggerEntity> findByConnectionIdOrderByLabelAsc(UUID connectionId);

  List<ServiceTriggerEntity> findByEnabledTrue();

  java.util.Optional<ServiceTriggerEntity> findByEndpointToken(String endpointToken);

  /**
   * Marks one item as seen by a trigger, atomically.
   *
   * @return 1 when this call claimed it, 0 when it had been seen already
   */
  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query(value = """
      insert into service_trigger_items (trigger_id, item_id) values (:triggerId, :itemId)
      on conflict do nothing
      """, nativeQuery = true)
  int claimItem(@org.springframework.data.repository.query.Param("triggerId") UUID triggerId,
                @org.springframework.data.repository.query.Param("itemId") String itemId);

  /** Forgets items a trigger saw long ago, so the table stays small. */
  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query(value = """
      delete from service_trigger_items where trigger_id = :triggerId and seen_at < :before
      """, nativeQuery = true)
  int forgetItemsBefore(@org.springframework.data.repository.query.Param("triggerId") UUID triggerId,
                        @org.springframework.data.repository.query.Param("before") java.time.Instant before);
}
