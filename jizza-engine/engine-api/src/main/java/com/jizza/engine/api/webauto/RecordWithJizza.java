package com.jizza.engine.api.webauto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Record with Jizza: a browser recording that also carries a video of the tab and a picture taken
 * before each step. The browser keeps them until the person chooses to send them; Jizza then asks
 * the AI, once, to suggest workflows made only of actions it already has. Each suggestion is a
 * normal draft in review, reviewed step by step and saved as an ordinary recorded workflow, so a
 * run never involves the AI.
 *
 * <p>Media status: {@code waiting} (recording; nothing sent yet), {@code received}, {@code
 * analysing}, {@code ready} (suggestions to review), {@code empty} (nothing to automate found),
 * {@code failed} ({@link Media#errorKind}), {@code steps_only} (the person sent no video), {@code
 * discarded}, {@code deleted} (files removed after use or after the keep-until date).
 */
public interface RecordWithJizza {

  /** Whether it is turned on here, and the longest recording allowed. */
  record Status(boolean enabled, int maxMinutes) {}

  Status status();

  /** The media of one of the person's recordings, its analysis and suggestions. */
  Media media(Access access, UUID recordingId);

  /** One video segment (a standalone WebM), decrypted for the person's own player. */
  byte[] segment(Access access, UUID recordingId, int idx);

  /** One picture (JPEG): {@code idx} as listed in {@link Media#frames()}. */
  byte[] frame(Access access, UUID recordingId, int idx);

  /** Asks for the suggestions again after a failure (the budget is checked first). */
  Media analyse(Access access, UUID recordingId);

  /** Sets one suggestion aside: its draft is discarded, nothing is saved. */
  Media dismiss(Access access, UUID recordingId, UUID suggestionId);

  /** The person's Record with Jizza data for the account export: no bytes, no typed values. */
  ObjectNode exportFor(UUID userId);

  /** Removes every file of the person's recordings, before the account itself goes. */
  void deleteAllFor(UUID userId);

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Media(UUID recordingId, String status, int maxMinutes, Long durationMs, long videoBytes,
               List<Segment> segments, List<Frame> frames, JsonNode cut, JsonNode hidden,
               String reason, String errorKind, String errorMessage, BigDecimal costUnits,
               String model, List<Suggestion> suggestions, List<LeftOut> leftOut,
               Instant receivedAt, Instant analysedAt, Instant expiresAt) {}

  record Segment(int idx, long startMs, long endMs, long bytes) {}

  /** A picture: {@code kind} {@code before} or {@code after} the step {@code seq}. */
  record Frame(int idx, int seq, String kind, Long videoMs) {}

  /**
   * One suggested workflow. {@code draftId} is the draft to review; {@code fromMs}/{@code toMs}
   * the part of the video it came from. Counts: steps, those needing the person, those the AI
   * added (checks, waits, loops), and those it could not map to an action.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Suggestion(UUID id, int idx, String name, String purpose, UUID draftId, String status,
                    UUID workflowId, int stepCount, int flagCount, int addedCount,
                    int unmappedCount, List<String> inputs, Long fromMs, Long toMs) {}

  /** A part of the recording that became no step, and why. */
  record LeftOut(String when, String what) {}
}
