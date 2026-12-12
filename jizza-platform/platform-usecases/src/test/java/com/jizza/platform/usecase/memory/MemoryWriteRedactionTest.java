package com.jizza.platform.usecase.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.cosmos.CosmosQueryService;
import com.jizza.engine.api.enums.DataClassification;
import com.jizza.engine.api.enums.MemoryCategory;
import com.jizza.engine.api.enums.MemorySource;
import com.jizza.engine.api.enums.MemoryStatus;
import com.jizza.engine.api.enums.MemoryWriteOutcome;
import com.jizza.engine.api.knowledge.KnowledgeEntry;
import com.jizza.engine.api.knowledge.KnowledgeStore;
import com.jizza.engine.api.memory.MemoryContextProvider;
import com.jizza.engine.api.memory.Memory;
import com.jizza.engine.api.memory.MemoryDraft;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.memory.MemoryWrite;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * JZ-31: the write endpoints answer with the fact as stored. A restricted fact's words must be
 * withheld there too, or they skip the step-up that reveal asks for.
 */
class MemoryWriteRedactionTest {

  private final UUID userId = UUID.randomUUID();
  private final UUID id = UUID.randomUUID();
  private final MemoryStore store = mock(MemoryStore.class);
  private final MemoryUseCase useCase =
      new MemoryUseCase(store, mock(MemoryContextProvider.class), mock(AgentDirectory.class));

  private Memory fact(boolean restricted) {
    return new Memory(id, userId, MemoryCategory.GENERAL, List.of(), DataClassification.PII,
        "secret words", null, null, 1, 0.5, MemorySource.USER, "user", true, MemoryStatus.ACTIVE,
        null, List.of(), null, null, null, null, restricted, 0, null);
  }

  @Test
  void writesOnARestrictedFactWithholdItsWords() {
    when(store.confirm(eq(userId), eq(id), any())).thenReturn(fact(true));
    when(store.retire(eq(userId), eq(id), anyString(), any())).thenReturn(fact(true));
    when(store.restore(eq(userId), eq(id), any())).thenReturn(fact(true));
    when(store.correct(eq(userId), eq(id), any(), any())).thenReturn(fact(true));

    assertThat(useCase.confirm(userId, id).content()).isNull();
    assertThat(useCase.retire(userId, id).content()).isNull();
    assertThat(useCase.restore(userId, id).content()).isNull();
    MemoryDraft change = new MemoryDraft(null, "x", null, null, null, 1.0, null, null, null, true,
        null, null, null);
    assertThat(useCase.correct(userId, id, change).content()).isNull();
  }

  @Test
  void createMatchingARestrictedFactWithholdsItsWords() {
    when(store.remember(eq(userId), any(), any()))
        .thenReturn(new MemoryWrite(fact(true), MemoryWriteOutcome.DUPLICATE, null));
    MemoryDraft draft = new MemoryDraft(MemoryCategory.GENERAL, "guess", null, null, null, 1.0,
        null, null, null, true, List.of(), null, null);

    MemoryWrite w = useCase.create(userId, draft);

    assertThat(w.memory().content()).isNull();
    assertThat(w.outcome()).isEqualTo(MemoryWriteOutcome.DUPLICATE);
  }

  @Test
  void anOrdinaryFactStillComesBackWhole() {
    when(store.confirm(eq(userId), eq(id), any())).thenReturn(fact(false));
    assertThat(useCase.confirm(userId, id).content()).isEqualTo("secret words");
  }

  @Test
  void cosmosFactAndNoteWritesWithholdRestrictedWords() {
    CosmosUseCase cosmos = new CosmosUseCase(mock(CosmosQueryService.class), store,
        mock(KnowledgeStore.class), mock(AgentDirectory.class));
    when(store.restrict(eq(userId), eq(id), anyBoolean(), any())).thenReturn(fact(true));
    assertThat(cosmos.restrictFact(userId, id, true).content()).isNull();

    KnowledgeEntry note = new KnowledgeEntry(id, userId, UUID.randomUUID(), "title", "note words",
        null, DataClassification.PII, null, null, null, true);
    KnowledgeEntry shown = CosmosUseCase.shown(note);
    assertThat(shown.content()).isNull();
    assertThat(shown.title()).isNull();
    assertThat(shown.id()).isEqualTo(id);
  }
}
