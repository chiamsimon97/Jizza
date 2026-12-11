package com.jizza.engine.api.channel;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G36/G38/G39/G40: messaging channels. The person links a chat account by sending a one-time code
 * from it; messages from that account reach the same Jizza with the same memory and are answered
 * there; questions can be answered with buttons; each link has its own choice of what it gets.
 */
public interface Channels {

  /** {@code choice} is everything, questions (questions and urgent notes), urgent or nothing. */
  record Link(UUID id, String kind, String displayName, boolean verified, String choice,
              Instant verifiedAt, Instant createdAt) {}

  /** A code to send from the chat app, and a link that opens the bot with it filled in. */
  record Pending(UUID linkId, String code, String openLink, Instant expiresAt) {}

  record Status(String kind, boolean configured, String botName, String receiving) {}

  record Away(Instant from, Instant until, boolean on) {}

  List<Status> status();

  List<Link> list(UUID userId);

  Pending startLink(UUID userId, String kind);

  Link setChoice(UUID userId, UUID linkId, String choice);

  void unlink(UUID userId, UUID linkId);

  Away away(UUID userId);

  Away setAway(UUID userId, Instant from, Instant until);

  /** One update from the messaging app, as it sent it (webhook or polling). */
  void receive(String kind, JsonNode update);

  /** Checks the webhook's shared secret. */
  boolean webhookSecretMatches(String kind, String secret);
}
