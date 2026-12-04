package com.jizza.engine.api.structure;

import com.jizza.engine.api.memory.Actor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The shape of one agent's record, declared so that facts said anywhere in chat land in it.
 *
 * <p>Kai, Vita and Cato each keep a structured record (Money, Health, Work). Each declares here the
 * kinds of row it keeps, as {@link Slot}s. The memory learner offers those slots to its model; a
 * fact that fits one is written through the owning agent, with all of that agent's own checks,
 * instead of becoming a loose memory sentence. The specialist router takes each agent's area from
 * {@link #routingHint()}.
 *
 * <p>An agent whose server switch is off answers {@code enabled() == false} and is left out
 * everywhere, so the app behaves exactly as before.
 */
public interface AgentStructure {

  /** The agent's key: {@code finance}, {@code health} or {@code professional}. */
  String agentKey();

  /** The agent's name as the user knows it, for the "Saved to Cato" chip. */
  String agentName();

  /** Whether the agent's record is switched on on this server. */
  boolean enabled();

  /** A sentence or two naming what belongs to this agent, for the specialist router. */
  String routingHint();

  /** The kinds of row this agent keeps. */
  List<Slot> slots();

  /**
   * Writes one fact into the record, or prepares a form for the user to save. Validates and
   * dedupes with the agent's own rules. Never throws for a bad value: answers {@code REJECTED}.
   */
  SlotWriteResult write(UUID userId, SlotWrite write, Actor actor);

  /**
   * Reverses one earlier {@code SAVED} or {@code UPDATED} write.
   *
   * @param before the row's values before that write, or null when the write created the row
   */
  void undo(UUID userId, String recordRef, com.fasterxml.jackson.databind.JsonNode before, Actor actor);

  /** One line describing a row as it stands now, or empty when it no longer exists. */
  Optional<String> describe(UUID userId, String recordRef);
}
