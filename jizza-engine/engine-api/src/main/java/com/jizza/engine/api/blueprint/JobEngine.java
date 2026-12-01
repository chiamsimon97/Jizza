package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The job runtime's state machine (spec 5.3) as a pure function: given a job's route and tokens, what
 * happens next. It never touches a database and never calls a model. The caller (the job service)
 * loads the job row under a lock, asks the engine, applies the effects (stage runs, notices, events)
 * and writes the tokens back in the same transaction.
 *
 * <p>The tokens say, for every line of the route, whether it has {@code done} (a token went along it) or
 * is {@code dead} (its path was not taken, so a Wait for all counts it as finished). A Choose path
 * kills the lines of the cases it did not take. A send back clears the lines between the target and
 * the sender, which is what makes those stages run again, each with a new attempt.
 */
public interface JobEngine {

  String DONE = "done";
  String DEAD = "dead";

  /** The key of a line in the tokens. */
  static String key(BlueprintGraph.Edge e) {
    return e.from() + "|" + e.to() + "|" + (e.branch() == null ? "" : e.branch());
  }

  record Tokens(Map<String, String> edges, Map<String, String> chosen, boolean awaitingPoster) {
    public Tokens {
      edges = edges == null ? Map.of() : Map.copyOf(edges);
      chosen = chosen == null ? Map.of() : Map.copyOf(chosen);
    }

    public static Tokens empty() {
      return new Tokens(Map.of(), Map.of(), false);
    }

    public JsonNode toJson() {
      ObjectNode out = Json.obj();
      out.set("edges", Json.toNode(new LinkedHashMap<>(edges)));
      out.set("chosen", Json.toNode(new LinkedHashMap<>(chosen)));
      out.put("awaitingPoster", awaitingPoster);
      return out;
    }

    public static Tokens from(JsonNode json) {
      if (json == null || !json.isObject()) return empty();
      Map<String, String> edges = new LinkedHashMap<>();
      json.path("edges").fields().forEachRemaining(e -> edges.put(e.getKey(), e.getValue().asText()));
      Map<String, String> chosen = new LinkedHashMap<>();
      json.path("chosen").fields().forEachRemaining(e -> chosen.put(e.getKey(), e.getValue().asText()));
      return new Tokens(edges, chosen, json.path("awaitingPoster").asBoolean(false));
    }
  }

  /**
   * What the engine reads: the route, the start form (for the defaults conditions read), the values
   * and the record so far, the priority, the tokens, and how many attempts each stage has had.
   */
  record Input(BlueprintGraph graph, List<Field> startForm, JsonNode startValues, JsonNode record,
               String priority, Tokens tokens, Map<String, Integer> attempts) {}

  /** Something the caller must do, in order. */
  sealed interface Effect permits Enter, Notify, Chose, Complete {}

  /** The job reaches a stage or gate: assign it and create its stage run with this attempt number. */
  record Enter(String nodeId, int attempt) implements Effect {}

  /** The job reaches a Notify step: tell the people it names. The job has already moved on. */
  record Notify(String nodeId) implements Effect {}

  /** A Choose path took a branch; {@code note} says why when a condition could not be read. */
  record Chose(String nodeId, String branch, String note) implements Effect {}

  /** A Hand back was reached: the job is done. */
  record Complete(String nodeId) implements Effect {}

  record Advance(Tokens tokens, List<Effect> effects) {}

  /**
   * A send back, planned.
   *
   * @param reopened the steps from the target to the sender, which run again
   * @param blocked the stages among them that are at their attempt limit; the send back is refused if any
   * @param advance the new tokens and the stage the job re-enters
   */
  record SendBack(List<String> reopened, List<String> blocked, Advance advance) {}

  /** A fresh job leaves its Start step. */
  Advance begin(Input in);

  /** The stage or gate {@code nodeId} is done: the job leaves it. */
  Advance finished(Input in, String nodeId);

  /** Plans sending the job back from {@code senderId} to {@code targetId} (a stage, a gate or "start"). */
  SendBack sendBack(Input in, String senderId, String targetId);

  /** After a send back to Start, the poster has amended the form and sends the job on again. */
  Advance resend(Input in);
}
