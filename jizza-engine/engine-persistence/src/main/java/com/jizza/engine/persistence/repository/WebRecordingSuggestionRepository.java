package com.jizza.engine.persistence.repository;

import com.jizza.engine.persistence.entity.WebRecordingSuggestionEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebRecordingSuggestionRepository
    extends JpaRepository<WebRecordingSuggestionEntity, UUID> {

  List<WebRecordingSuggestionEntity> findByRecordingIdOrderByIdxAsc(UUID recordingId);

  Optional<WebRecordingSuggestionEntity> findByDraftId(UUID draftId);

  List<WebRecordingSuggestionEntity> findByOwnerId(UUID ownerId);
}
