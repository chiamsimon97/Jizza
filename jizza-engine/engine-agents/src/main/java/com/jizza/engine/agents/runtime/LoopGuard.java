package com.jizza.engine.agents.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Notices an agent going round in circles within one run, and stops it before the iteration cap
 * does with no reason given (an idea taken from Hermes Agent's tool guardrails).
 *
 * <p>Three patterns count: the same call with the same arguments coming back with the same result
 * again and again; a short cycle of calls (A, B, A, B...) repeating with the same results; and the
 * same call failing the same way again. The first time a pattern reaches its notice threshold the
 * agent is told, inside the tool result, that it is repeating itself and must change approach or
 * answer. If it carries on, the next repeat is not run at all and the run ends with a plain reason.
 *
 * <p>Pollers (names ending {@code _poll}, {@code _status}, {@code _get_result} or {@code wait}) are
 * expected to be called again with the same arguments, so only their identical-result streak
 * counts, and at a higher threshold. Nothing here decides whether a call is allowed: the
 * Capability Registry still judges every call it does run.
 */
public final class LoopGuard {

  /** What to do with one call. */
  public enum Verdict { RUN, STOP }

  private record Seen(String signature, String outcome, boolean ok) {}

  private final boolean enabled;
  private final int noticeAt;
  private final int stopAt;
  private final List<Seen> history = new ArrayList<>();
  private String stopReason;
  /** Once a cycle was noticed: its length, so the next call that carries it on is not run. */
  private int cyclePeriod;
  private String stoppedTool;

  public LoopGuard(boolean enabled, int noticeAt, int stopAt) {
    this.enabled = enabled;
    this.noticeAt = Math.max(2, noticeAt);
    this.stopAt = Math.max(this.noticeAt + 1, stopAt);
  }

  /** Before running a call: STOP when running it again would only repeat a loop already noticed. */
  public Verdict before(ToolCall call) {
    if (!enabled || stopReason != null) return stopReason == null ? Verdict.RUN : Verdict.STOP;
    String sig = signature(call);
    int streak = sameOutcomeStreak(sig);
    int limit = poller(call.name()) ? stopAt * 2 : stopAt;
    if (streak + 1 >= limit) {
      stop(call.name(), "it called " + call.name() + " " + streak
          + " times with the same details and kept getting the same answer");
      return Verdict.STOP;
    }
    int failures = failureStreak(sig);
    if (!poller(call.name()) && failures + 1 >= stopAt - 1 && failures >= noticeAt - 1) {
      stop(call.name(), call.name() + " kept failing the same way");
      return Verdict.STOP;
    }
    if (cyclePeriod > 0 && history.size() >= cyclePeriod
        && history.get(history.size() - cyclePeriod).signature().equals(sig)) {
      stop(call.name(), "it kept repeating the same few steps in a circle");
      return Verdict.STOP;
    }
    return Verdict.RUN;
  }

  /** After running a call: records it, and adds a note to the result when a loop shows. */
  public ToolResult after(ToolCall call, ToolResult result) {
    if (!enabled) return result;
    String sig = signature(call);
    String outcome = outcome(result);
    history.add(new Seen(sig, outcome, result.ok()));
    String note = null;
    int streak = sameOutcomeStreak(sig);
    int noticeLimit = poller(call.name()) ? noticeAt * 2 : noticeAt;
    if (streak == noticeLimit) {
      note = "You have now made this exact call " + streak + " times and got the same result each time. "
          + "Repeating it will not change anything: try a different approach, or answer with what you have.";
    } else if (!result.ok() && !poller(call.name()) && failureStreak(sig) == noticeAt - 1) {
      note = "This call failed the same way again. Do not repeat it unchanged: change the details, "
          + "use another tool, or tell the person what is blocking you.";
    } else if (cyclePeriod == 0 && cycleLaps() >= noticeAt) {
      cyclePeriod = period(noticeAt);
      note = "You are repeating the same few calls in a circle with the same results. "
          + "Stop and answer with what you have, or try something different.";
    }
    if (note == null) return result;
    if (!result.ok()) return ToolResult.error(result.error() + "\n\n[Jizza] " + note);
    ObjectNode wrapped = Json.obj();
    wrapped.set("result", result.output() == null ? Json.obj().nullNode() : result.output());
    wrapped.put("jizza_note", note);
    return ToolResult.ok(wrapped);
  }

  /** The synthetic result for a call that was not run because of a loop. */
  public ToolResult stoppedResult() {
    return ToolResult.error("Not run: Jizza stopped this run because " + stopReason + ".");
  }

  public boolean stopped() { return stopReason != null; }

  public String stopReason() { return stopReason; }

  public String stoppedTool() { return stoppedTool; }

  /** What the person is told when the run ends on a loop. */
  public String plainMessage() {
    return "I stopped before finishing because " + stopReason
        + ". Tell me what to try differently, or check the step that keeps failing.";
  }

  private void stop(String tool, String reason) {
    this.stopReason = reason;
    this.stoppedTool = tool;
  }

  // --- patterns -------------------------------------------------------------------------------

  /** How many of the latest calls in a row had this signature (any outcome when outcome null). */
  private int identicalStreak(String sig, String outcome) {
    int n = 0;
    for (int i = history.size() - 1; i >= 0; i--) {
      Seen s = history.get(i);
      if (!s.signature().equals(sig) || (outcome != null && !s.outcome().equals(outcome))) break;
      n++;
    }
    return n;
  }

  /** The latest calls in a row with this signature and the same outcome as the newest of them. */
  private int sameOutcomeStreak(String sig) {
    if (history.isEmpty()) return 0;
    Seen last = history.get(history.size() - 1);
    if (!last.signature().equals(sig)) return 0;
    return identicalStreak(sig, last.outcome());
  }

  /** The latest failures in a row of this exact call with the same error. */
  private int failureStreak(String sig) {
    if (history.isEmpty()) return 0;
    Seen last = history.get(history.size() - 1);
    if (last.ok() || !last.signature().equals(sig)) return 0;
    int n = 0;
    for (int i = history.size() - 1; i >= 0; i--) {
      Seen s = history.get(i);
      if (s.ok() || !s.signature().equals(sig) || !s.outcome().equals(last.outcome())) break;
      n++;
    }
    return n;
  }

  /** How many full laps of a repeating cycle of 2 to 4 calls (calls and results) end the history. */
  private int cycleLaps() {
    int best = 0;
    for (int p = 2; p <= 4; p++) best = Math.max(best, laps(keys(), p));
    return best;
  }

  /** The shortest cycle length that has at least {@code laps} laps at the end of the history. */
  private int period(int laps) {
    for (int p = 2; p <= 4; p++) if (laps(keys(), p) >= laps) return p;
    return 0;
  }

  private List<String> keys() {
    List<String> keys = new ArrayList<>();
    for (Seen s : history) keys.add(s.signature() + "#" + s.outcome());
    return keys;
  }

  private static int laps(List<String> keys, int period) {
    if (keys.size() < period * 2) return 0;
    List<String> lap = keys.subList(keys.size() - period, keys.size());
    if (lap.stream().distinct().count() < 2) return 0; // one call repeated is a streak, not a cycle
    int laps = 1;
    for (int end = keys.size() - period; end - period >= 0; end -= period) {
      if (!keys.subList(end - period, end).equals(lap)) break;
      laps++;
    }
    return laps;
  }

  // --- helpers --------------------------------------------------------------------------------

  static String signature(ToolCall call) {
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    return call.name() + "|" + Hashing.sha256Hex(canonical(args));
  }

  private static String outcome(ToolResult result) {
    String body = result.ok() ? Json.write(result.output()) : "error:" + result.error();
    return Hashing.sha256Hex(body == null ? "" : body);
  }

  /** Arguments with object keys sorted, so the same details in another order count as the same. */
  static String canonical(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) return "null";
    if (node.isObject()) {
      List<String> names = new ArrayList<>();
      node.fieldNames().forEachRemaining(names::add);
      names.sort(String::compareTo);
      StringBuilder sb = new StringBuilder("{");
      for (String name : names) {
        if (sb.length() > 1) sb.append(',');
        sb.append(Json.write(com.fasterxml.jackson.databind.node.TextNode.valueOf(name)))
            .append(':').append(canonical(node.get(name)));
      }
      return sb.append('}').toString();
    }
    if (node.isArray()) {
      StringBuilder sb = new StringBuilder("[");
      for (JsonNode item : node) {
        if (sb.length() > 1) sb.append(',');
        sb.append(canonical(item));
      }
      return sb.append(']').toString();
    }
    return Json.write(node);
  }

  static boolean poller(String name) {
    if (name == null) return false;
    String n = name.toLowerCase(Locale.ROOT);
    return n.endsWith("_poll") || n.endsWith("_status") || n.endsWith("_get_result")
        || n.endsWith("wait") || n.endsWith("_wait_for");
  }
}
