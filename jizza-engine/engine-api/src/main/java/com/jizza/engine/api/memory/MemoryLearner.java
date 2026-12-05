package com.jizza.engine.api.memory;

import java.util.UUID;

/**
 * Promotes durable facts out of a finished conversation turn into long-term memory.
 *
 * <p>Selective by design: most of a conversation is not worth keeping, so only facts that will
 * still be true and useful later are promoted, and only when the user has auto-learn switched on.
 * Implementations run off the request thread; a failure never affects the reply.
 */
public interface MemoryLearner {

  void afterTurn(Turn turn);

  /**
   * @param handledAgents agents (by key) that already showed or saved a record row in this turn,
   *                      so the learner does not offer the same row twice
   */
  record Turn(UUID userId, UUID conversationId, UUID userMessageId, String userText,
              String assistantText, java.util.Set<String> handledAgents) {

    public Turn {
      handledAgents = handledAgents == null ? java.util.Set.of() : java.util.Set.copyOf(handledAgents);
    }

    public Turn(UUID userId, UUID conversationId, UUID userMessageId, String userText,
                String assistantText) {
      this(userId, conversationId, userMessageId, userText, assistantText, java.util.Set.of());
    }
  }
}
