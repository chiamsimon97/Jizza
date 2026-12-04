package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.DeviceFileEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DeviceFileRepository extends JpaRepository<DeviceFileEntity, UUID> {
  List<DeviceFileEntity> findByCommandIdOrderByCreatedAtAsc(UUID commandId);

  /** Every file the devices of one person uploaded or were handed: removed with the account. */
  @Query("select f from DeviceFileEntity f where f.deviceId in "
      + "(select d.id from DeviceEntity d where d.ownerUserId = :ownerId)")
  List<DeviceFileEntity> findAllOwnedBy(UUID ownerId);
}
