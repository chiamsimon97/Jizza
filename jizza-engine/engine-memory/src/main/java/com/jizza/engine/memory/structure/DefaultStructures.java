package com.jizza.engine.memory.structure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.MemoryCategory;
import com.jizza.engine.api.enums.MemorySource;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.memory.MemoryDraft;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.memory.MemoryWrite;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.structure.AgentStructure;
import com.jizza.engine.api.structure.Slot;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.Json;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link Structures}: the registry of every agent's record structure, the write log behind the
 * chat's Undo, and the pointer memories that keep Jizza aware of what went into a record.
 *
 * <p>A written fact keeps one memory, a pointer: its sentence, with {@code data.structure} naming
 * the slot and the row. The record holds the value; the pointer lets Jizza and memory search find
 * it and shows it under the message it came from. Undo removes the row (or puts back the values it
 * had) and retires the pointer.
 */
@Service
public class DefaultStructures implements Structures {

  private static final Logger log = LoggerFactory.getLogger(DefaultStructures.class);
  private static final SecureRandom RANDOM = new SecureRandom();

  /** How long after a write its Undo still works. */
  static final Duration UNDO_WINDOW = Duration.ofDays(7);

  private final ObjectProvider<AgentStructure> structures;
  private final MemoryStore memory;
  private final JdbcTemplate jdbc;
  private final AuditLog audit;

  public DefaultStructures(ObjectProvider<AgentStructure> structures, MemoryStore memory,
                           JdbcTemplate jdbc, AuditLog audit) {
    this.structures = structures;
    this.memory = memory;
    this.jdbc = jdbc;
    this.audit = audit;
  }

  @jakarta.persistence.PersistenceContext
  private jakarta.persistence.EntityManager entityManager;

  @Override
  public List<AgentStructure> enabled() {
    return structures.orderedStream().filter(AgentStructure::enabled).toList();
  }

  @Override
  public Optional<AgentStructure> forAgent(String agentKey) {
    if (agentKey == null) return Optional.empty();
    String key = agentKey.toLowerCase(Locale.ROOT);
    return enabled().stream().filter(s -> s.agentKey().equalsIgnoreCase(key)).findFirst();
  }

  @Override
  public Optional<Slot> slot(String slotId) {
    if (slotId == null) return Optional.empty();
    return enabled().stream().flatMap(s -> s.slots().stream())
        .filter(s -> s.id().equalsIgnoreCase(slotId.strip())).findFirst();
  }

  @Override
  public Outcome write(UUID userId, SlotWrite write, Actor actor) {
    Optional<Slot> slot = slot(write.slotId());
    if (slot.isEmpty()) return new Outcome(SlotWriteResult.rejected("No such slot " + write.slotId()), null, null);
    AgentStructure owner = forAgent(slot.get().agentKey()).orElse(null);
    if (owner == null) return new Outcome(SlotWriteResult.rejected("The agent is switched off"), null, null);
    SlotWriteResult result;
    try {
      result = owner.write(userId, new SlotWrite(slot.get().id(), write.values() == null ? Json.obj() : write.values(),
          write.sentence(), write.sourceMessageId(), write.force()), actor);
    } catch (ValidationException | NotFoundException e) {
      result = SlotWriteResult.rejected(e.getMessage());
    } catch (RuntimeException e) {
      log.warn("Writing to slot {} failed for user {}", slot.get().id(), userId, e);
      result = SlotWriteResult.rejected("Could not save it");
    }
    if (result == null) result = SlotWriteResult.rejected("Nothing was saved");
    return switch (result.status()) {
      case SAVED, UPDATED -> logged(userId, owner, slot.get(), write, result, actor);
      case NEEDS_CONFIRM -> new Outcome(result, result.form(), null);
      case DUPLICATE -> new Outcome(result, null, null);
      case REJECTED -> new Outcome(result, null, null);
    };
  }

  private Outcome logged(UUID userId, AgentStructure owner, Slot slot, SlotWrite write,
                         SlotWriteResult result, Actor actor) {
    String token = token();
    UUID memoryId = pointer(userId, owner, slot, write, result, actor);
    jdbc.update("""
        insert into structure_write (user_id, agent_key, slot_id, record_ref, status, token,
          source_message_id, memory_id, slot_values, before, summary)
        values (?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?)""",
        userId, owner.agentKey(), slot.id(), result.recordRef(),
        result.status() == SlotWriteResult.Status.SAVED ? "saved" : "updated", token,
        write.sourceMessageId(), memoryId, Json.write(write.values() == null ? Json.obj() : write.values()),
        result.before() == null ? null : Json.write(result.before()), clip(result.summary(), 300));
    ObjectNode detail = Json.obj().put("slot", slot.id()).put("ref", result.recordRef());
    if (write.sourceMessageId() != null) detail.put("message", write.sourceMessageId().toString());
    audit.record(userId, actor.type() == null ? ActorType.SYSTEM : actor.type(), actor.id(),
        "structure.write", result.recordRef(), detail);
    return new Outcome(result, chip(owner, slot, result, token), token);
  }

  /** The "Saved to Cato · Certifications: …  Undo · Open" chip on the reply. */
  static UiAction chip(AgentStructure owner, Slot slot, SlotWriteResult result, String token) {
    ObjectNode p = Json.obj()
        .put("agentKey", owner.agentKey()).put("agentName", owner.agentName())
        .put("slot", slot.id()).put("label", slot.label())
        .put("summary", result.summary() == null ? slot.label() : result.summary())
        .put("status", result.status().name().toLowerCase(Locale.ROOT))
        .put("token", token);
    if (slot.screen() != null) p.put("screen", slot.screen());
    return new UiAction(SAVED_ACTION, p);
  }

  private UUID pointer(UUID userId, AgentStructure owner, Slot slot, SlotWrite write,
                       SlotWriteResult result, Actor actor) {
    String sentence = write.sentence() == null || write.sentence().isBlank()
        ? result.summary() : write.sentence().strip();
    if (sentence == null || sentence.isBlank()) return null;
    ObjectNode data = Json.obj();
    data.putObject("structure").put("agent", owner.agentKey()).put("slot", slot.id())
        .put("ref", result.recordRef());
    try {
      MemoryWrite w = memory.remember(userId, new MemoryDraft(category(owner.agentKey()),
          clip(sentence + " (" + owner.agentName() + " · " + slot.label() + ")", 1000), null, data,
          slot.classification(), 1.0, null, MemorySource.CONVERSATION,
          write.sourceMessageId() == null ? "structure:" + result.recordRef()
              : "message:" + write.sourceMessageId(), false, List.of(), null, null), actor);
      // Inside a caller's transaction (a memory review approval) the pointer is not written yet;
      // write it now, so the log row below can point at it.
      if (entityManager != null && org.springframework.transaction.support.TransactionSynchronizationManager
          .isActualTransactionActive()) {
        entityManager.flush();
      }
      return w.memory().id();
    } catch (RuntimeException e) {
      // The record is what matters; a missing pointer costs only a search hit.
      log.warn("Could not keep the memory pointer for {}", result.recordRef(), e);
      return null;
    }
  }

  public static MemoryCategory category(String agentKey) {
    return switch (agentKey.toLowerCase(Locale.ROOT)) {
      case "finance" -> MemoryCategory.FINANCE;
      case "health" -> MemoryCategory.HEALTH;
      case "professional" -> MemoryCategory.PROFESSIONAL;
      default -> MemoryCategory.GENERAL;
    };
  }

  @Override
  @Transactional
  public void undo(UUID userId, String undoToken) {
    if (undoToken == null || undoToken.isBlank()) throw new NotFoundException("Saved fact", undoToken);
    var rows = jdbc.queryForList("""
        select id, agent_key, record_ref, before, memory_id, created_at, undone_at
        from structure_write where token = ? and user_id = ? for update""", undoToken.strip(), userId);
    if (rows.isEmpty()) throw new NotFoundException("Saved fact", undoToken);
    var row = rows.getFirst();
    if (row.get("undone_at") != null) return;
    Instant at = ((Timestamp) row.get("created_at")).toInstant();
    if (at.plus(UNDO_WINDOW).isBefore(Instant.now())) {
      throw new ValidationException("This was saved more than " + UNDO_WINDOW.toDays()
          + " days ago. Change it on the record's own page instead.");
    }
    String agentKey = (String) row.get("agent_key");
    AgentStructure owner = structures.orderedStream()
        .filter(s -> s.agentKey().equalsIgnoreCase(agentKey)).findFirst()
        .orElseThrow(() -> new ValidationException("That agent is switched off, so this can't be undone now"));
    Object beforeRaw = row.get("before");
    JsonNode before = beforeRaw == null ? null : Json.read(beforeRaw.toString());
    Actor actor = Actor.user(userId);
    owner.undo(userId, (String) row.get("record_ref"), before, actor);
    UUID memoryId = (UUID) row.get("memory_id");
    if (memoryId != null) {
      try {
        memory.retire(userId, memoryId, "Undone from the chat", actor);
      } catch (RuntimeException e) {
        log.debug("Pointer {} was already gone", memoryId);
      }
    }
    jdbc.update("update structure_write set undone_at = now() where id = ?", row.get("id"));
    audit.record(userId, ActorType.USER, userId, "structure.undo", (String) row.get("record_ref"), null);
  }

  /** The actions a turn's chips and forms add to the reply, persisted and pushed to the chat. */
  public static ArrayNode actions(List<UiAction> actions) {
    ArrayNode out = Json.mapper().createArrayNode();
    for (UiAction a : actions) out.add(Json.obj().put("type", a.type()).set("payload", a.payload()));
    return out;
  }

  private static String token() {
    byte[] b = new byte[18];
    RANDOM.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  private static String clip(String s, int max) {
    if (s == null) return null;
    return s.length() <= max ? s : s.substring(0, max - 1) + "…";
  }
}
