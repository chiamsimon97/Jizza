package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.WebRecordingMediaEntity;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WebRecordingMediaRepository extends JpaRepository<WebRecordingMediaEntity, UUID> {

  List<WebRecordingMediaEntity> findByOwnerId(UUID ownerId);

  /** Media whose keep-until has passed and that still has files. */
  List<WebRecordingMediaEntity> findByStatusNotInAndExpiresAtBefore(Collection<String> statuses,
                                                                    Instant before);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select m from WebRecordingMediaEntity m where m.recordingId = :id")
  Optional<WebRecordingMediaEntity> lockById(UUID id);
}
