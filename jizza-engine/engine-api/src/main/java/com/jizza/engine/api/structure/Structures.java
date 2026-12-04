package com.jizza.engine.api.structure;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.memory.Actor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Every switched-on agent's record structure in one place: the memory learner, the specialist
 * router, the memory review and the chat's Undo all go through here.
 */
public interface Structures {

  /** The structures of agents switched on on this server. */
  List<AgentStructure> enabled();

  Optional<AgentStructure> forAgent(String agentKey);

  Optional<Slot> slot(String slotId);

  /**
   * Sends a fact to its slot and, when it was written, logs the write for Undo and returns the
   * chip to show. Never throws: a failure answers {@code REJECTED}.
   */
  Outcome write(UUID userId, SlotWrite write, Actor actor);

  /** Undoes one write the user made in the last few days. */
  void undo(UUID userId, String undoToken);

  /**
   * @param result what the owning agent answered
   * @param chip   the {@code structure_saved} action for the reply (null unless written or a form)
   * @param token  the Undo token, when written
   */
  record Outcome(SlotWriteResult result, com.jizza.engine.api.orchestrator.UiAction chip, String token) {}

  /** The chip's action type: a fact that went into an agent's record. */
  String SAVED_ACTION = "structure_saved";

  /** A short JSON view of the enabled slots, for prompts. */
  static ObjectNode catalog(List<AgentStructure> structures) {
    ObjectNode out = com.jizza.engine.api.util.Json.obj();
    com.fasterxml.jackson.databind.node.ArrayNode slots = out.putArray("slots");
    for (AgentStructure s : structures) {
      for (Slot slot : s.slots()) {
        ObjectNode n = slots.addObject().put("id", slot.id()).put("fits", slot.description());
        ObjectNode fields = n.putObject("fields");
        for (Slot.Field f : slot.fields()) fields.put(f.name(), (f.required() ? "required; " : "") + f.hint());
      }
    }
    return out;
  }
}
