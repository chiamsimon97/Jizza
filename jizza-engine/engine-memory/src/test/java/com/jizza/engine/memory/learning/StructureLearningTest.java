package com.jizza.engine.memory.learning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.DataClassification;
import com.jizza.engine.api.enums.MemoryWriteOutcome;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.llm.CostAccountant;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.memory.Memory;
import com.jizza.engine.api.memory.MemoryDraft;
import com.jizza.engine.api.memory.MemoryLearner;
import com.jizza.engine.api.memory.MemorySettings;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.memory.MemoryWrite;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.structure.AgentStructure;
import com.jizza.engine.api.structure.ConfirmPolicy;
import com.jizza.engine.api.structure.Slot;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.memory.config.MemoryProperties;
import com.jizza.engine.memory.config.MemoryScopes;
import com.jizza.engine.memory.structure.ReplyActions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Facts that fit an agent's record go there instead of loose memory (Cato spec 3.4, fixtures S1-S8). */
class StructureLearningTest {

  private final UUID userId = UUID.randomUUID();
  private MemoryStore store;
  private LlmClient llm;
  private Structures structures;
  private ReplyActions replyActions;
  private MemoryProperties props;
  private ConversationMemoryLearner learner;
  private final List<SlotWrite> written = new ArrayList<>();
  private SlotWriteResult answer;

  private final AgentStructure cato = new FakeStructure("professional", "Cato",
      new Slot("professional.certification", "Certifications", "A certification", List.of(
          Slot.Field.required("name", "text"), Slot.Field.of("issuedOn", "YYYY-MM-DD")),
          ConfirmPolicy.AUTO, DataClassification.NONE, "/career?view=certifications"));
  private final AgentStructure vita = new FakeStructure("health", "Vita",
      new Slot("health.reading", "Readings", "A reading", List.of(Slot.Field.required("kind", "bp")),
          ConfirmPolicy.ASK, DataClassification.HEALTH, "/health"));

  @org.junit.jupiter.api.Test
  void aSlotListTooLongForOneTurnLeavesOutTheLargestRecordFirst() {
    int catoOnly = com.jizza.engine.api.util.Json.write(
        com.jizza.engine.api.structure.Structures.catalog(List.of(cato))).length();
    int vitaOnly = com.jizza.engine.api.util.Json.write(
        com.jizza.engine.api.structure.Structures.catalog(List.of(vita))).length();
    int room = Math.max(catoOnly, vitaOnly) + 5;
    String prompt = ConversationMemoryLearner.prompt("hi", null, List.of(), List.of(cato, vita), room);
    String kept = catoOnly > vitaOnly ? "health.reading" : "professional.certification";
    String dropped = catoOnly > vitaOnly ? "professional.certification" : "health.reading";
    org.assertj.core.api.Assertions.assertThat(prompt).contains(kept).doesNotContain(dropped);
    org.assertj.core.api.Assertions.assertThat(ConversationMemoryLearner.prompt("hi", null, List.of(), List.of(cato, vita), 10))
        .doesNotContain("\"slots\"");
  }

  @BeforeEach
  void setUp() {
    store = mock(MemoryStore.class);
    llm = mock(LlmClient.class);
    CostAccountant costs = mock(CostAccountant.class);
    props = new MemoryProperties();
    props.getExtraction().setAsync(false);
    when(costs.withinBudget(userId)).thenReturn(true);
    when(llm.modelFor(ModelTier.ROUTING)).thenReturn("cheap-model");
    when(store.settings(userId)).thenReturn(MemorySettings.defaults());
    when(store.subjects(eq(userId), any())).thenReturn(List.of());
    when(store.remember(eq(userId), any(), any())).thenAnswer(inv -> new MemoryWrite(
        memory(inv.getArgument(1)), MemoryWriteOutcome.CREATED, null));
    structures = mock(Structures.class);
    when(structures.enabled()).thenReturn(List.of(cato, vita));
    when(structures.write(eq(userId), any(), any())).thenAnswer(inv -> {
      written.add(inv.getArgument(1));
      UiAction chip = answer.status() == SlotWriteResult.Status.NEEDS_CONFIRM ? answer.form()
          : answer.written() ? new UiAction(Structures.SAVED_ACTION, Json.obj().put("token", "t1")) : null;
      return new Structures.Outcome(answer, chip, answer.written() ? "t1" : null);
    });
    replyActions = mock(ReplyActions.class);
    learner = new ConversationMemoryLearner(store, llm, costs, new MemoryScopes(props), props, mock(AuditLog.class));
    learner.setStructures(structures, replyActions);
  }

  @Test
  void aFactThatFitsASlotGoesToTheRecordAndTheReplyGetsAChip() {
    answer = SlotWriteResult.saved("cato_certification:1", "Certifications: AWS SAA");
    reply("""
        {"facts":[{"content":"Chiam holds the AWS Solutions Architect Associate certification",
          "category":"professional","confidence":0.95,
          "slot":"professional.certification","values":{"name":"AWS Solutions Architect Associate","issuedOn":"2026-12-04"}}]}""");

    int n = learner.learn(turn("I finished the AWS Solutions Architect Associate today"));

    assertThat(n).isEqualTo(1);
    assertThat(written).singleElement().satisfies(w -> {
      assertThat(w.slotId()).isEqualTo("professional.certification");
      assertThat(w.values().path("name").asText()).isEqualTo("AWS Solutions Architect Associate");
      assertThat(w.force()).isFalse();
    });
    // The record holds it: no loose memory sentence besides the pointer the registry keeps.
    verify(store, never()).remember(eq(userId), any(), any());
    ArgumentCaptor<List<UiAction>> shown = ArgumentCaptor.captor();
    verify(replyActions).add(any(), shown.capture());
    assertThat(shown.getValue()).singleElement().extracting(UiAction::type).isEqualTo(Structures.SAVED_ACTION);
  }

  @Test
  void theSlotCatalogIsInThePromptOnlyWhileAnAgentIsOn() {
    answer = SlotWriteResult.rejected("x");
    reply("{\"facts\":[]}");
    learner.learn(turn("Just testing the memory with a long enough sentence"));
    ArgumentCaptor<List<Msg>> prompt = ArgumentCaptor.captor();
    verify(llm).complete(any(String.class), prompt.capture(), any());
    assertThat(prompt.getValue().get(0).text()).contains("Agent records");
    assertThat(prompt.getValue().get(1).text()).contains("professional.certification");

    when(structures.enabled()).thenReturn(List.of());
    learner.learn(turn("Just testing the memory with a long enough sentence"));
    verify(llm, org.mockito.Mockito.times(2)).complete(any(String.class), prompt.capture(), any());
    assertThat(prompt.getValue().get(0).text()).doesNotContain("Agent records");
    assertThat(prompt.getValue().get(1).text()).doesNotContain("slots");
  }

  @Test
  void anAskSlotPutsTheAgentsFormOnTheReplyAndSavesNothing() {
    UiAction form = new UiAction("vita_form", Json.obj().put("id", "f1").put("form", "reading"));
    answer = SlotWriteResult.confirm(form, "Readings");
    reply("""
        {"facts":[{"content":"The user's blood pressure was 150/95 this morning","category":"health",
          "confidence":0.9,"slot":"health.reading","values":{"kind":"bp","value":150,"value2":95}}]}""");

    learner.learn(turn("My BP this morning was 150/95"));

    verify(store, never()).remember(eq(userId), any(), any());
    ArgumentCaptor<List<UiAction>> shown = ArgumentCaptor.captor();
    verify(replyActions).add(any(), shown.capture());
    assertThat(shown.getValue()).containsExactly(form);
  }

  @Test
  void aRejectedFactIsKeptAsAnOrdinaryMemory() {
    answer = SlotWriteResult.rejected("Not a person in Vita's household list");
    reply("""
        {"facts":[{"content":"Ravi's blood pressure was 150/95","category":"health","confidence":0.9,
          "about":[{"name":"Ravi","kind":"person","relation":"friend"}],
          "slot":"health.reading","values":{"kind":"bp","value":150}}]}""");
    when(store.upsertSubject(eq(userId), any(), any())).thenAnswer(inv -> new com.jizza.engine.api.memory.MemorySubject(
        UUID.randomUUID(), userId, com.jizza.engine.api.enums.SubjectKind.PERSON, "Ravi", "friend",
        List.of(), null, null, List.of(), List.of(), null, null));

    learner.learn(turn("Ravi told me his BP was 150/95 today"));

    assertThat(written).singleElement().satisfies(w ->
        assertThat(w.values().path("_about").get(0).asText()).isEqualTo("Ravi"));
    verify(store).remember(eq(userId), any(), any());
    verify(replyActions, never()).add(any(), any());
  }

  @Test
  void anAgentThatAlreadyHandledTheMessageIsNotOfferedAgain() {
    answer = SlotWriteResult.saved("x", "y");
    reply("""
        {"facts":[{"content":"BP was 150/95","category":"health","confidence":0.9,
          "slot":"health.reading","values":{"kind":"bp"}}]}""");

    learner.learn(new MemoryLearner.Turn(userId, UUID.randomUUID(), UUID.randomUUID(),
        "My BP this morning was 150/95", "Here is the form.", Set.of("health")));

    // Vita's slots were not offered, so the fact is an ordinary memory, never a second form.
    assertThat(written).isEmpty();
    verify(store).remember(eq(userId), any(), any());
  }

  @Test
  void aDuplicateIsNeitherSavedAgainNorKeptAsMemory() {
    answer = SlotWriteResult.duplicate("cato_certification:1", "Certifications: AWS SAA");
    reply("""
        {"facts":[{"content":"Chiam holds AWS SAA","category":"professional","confidence":0.95,
          "slot":"professional.certification","values":{"name":"AWS SAA"}}]}""");
    learner.learn(turn("I hold the AWS Solutions Architect Associate"));
    verify(store, never()).remember(eq(userId), any(), any());
    verify(replyActions, never()).add(any(), any());
  }

  @Test
  void organizationContentNeverLandsInAPersonalRecord() {
    answer = SlotWriteResult.saved("x", "y");
    reply("""
        {"facts":[{"content":"Chiam holds AWS SAA","category":"professional","confidence":0.95,
          "slot":"professional.certification","values":{"name":"AWS SAA"}}]}""");
    try (var scope = com.jizza.engine.api.memory.OrgContentScope.open(UUID.randomUUID())) {
      learner.learn(turn("I hold the AWS Solutions Architect Associate"));
    }
    assertThat(written).isEmpty();
  }

  private void reply(String text) {
    when(llm.complete(any(String.class), any(), any()))
        .thenReturn(new LlmResponse(text, List.of(), "end_turn", 100, 50, "cheap-model"));
  }

  private MemoryLearner.Turn turn(String userText) {
    return new MemoryLearner.Turn(userId, UUID.randomUUID(), UUID.randomUUID(), userText, "Noted.");
  }

  private Memory memory(MemoryDraft d) {
    return new Memory(UUID.randomUUID(), userId, d.category(), List.of(), null, d.content(),
        d.factKey(), null, 0.9, 0.5, d.source(), d.sourceRef(), false, null, null, d.subjectIds(),
        null, null, null, null, false, 0, null);
  }

  private record FakeStructure(String agentKey, String agentName, Slot slot) implements AgentStructure {
    @Override public boolean enabled() { return true; }
    @Override public String routingHint() { return "hint"; }
    @Override public List<Slot> slots() { return List.of(slot); }
    @Override public SlotWriteResult write(UUID userId, SlotWrite write, Actor actor) { return null; }
    @Override public void undo(UUID userId, String recordRef, JsonNode before, Actor actor) {}
    @Override public Optional<String> describe(UUID userId, String recordRef) { return Optional.empty(); }
  }
}
