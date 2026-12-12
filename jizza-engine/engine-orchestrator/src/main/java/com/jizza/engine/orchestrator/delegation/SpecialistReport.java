package com.jizza.engine.orchestrator.delegation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.agent.AgentResult;
import com.jizza.engine.api.tool.ToolCall;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a specialist hands back, in a shape the manager can act on rather than free text alone:
 * whether it finished ({@code done}, {@code partly}, {@code blocked}, {@code failed} or
 * {@code stopped}), what is still open, and which tools it used.
 *
 * <p>The specialist is asked to end its answer with two short lines, "Status: …" and "Left: …".
 * Those are read and taken off the answer. When it leaves them out, the status is worked out from
 * the run itself, so there is always one.
 */
final class SpecialistReport {

  static final String DONE = "done";
  static final String PARTLY = "partly";
  static final String BLOCKED = "blocked";
  static final String FAILED = "failed";
  static final String STOPPED = "stopped";

  /** Added to the task the specialist is given. */
  static final String ASK = """


      When you finish, end your answer with these two lines:
      Status: done, partly done or blocked
      Left: what is still open or needs the user, or none""";

  private static final Pattern STATUS = Pattern.compile(
      "(?im)^\\s*\\**status\\**\\s*:\\s*\\**\\s*(done|finished|complete|completed|partly(?: done)?|partial|partially done|blocked|stuck)\\b.*$");
  private static final Pattern LEFT = Pattern.compile("(?im)^\\s*\\**left\\**\\s*:\\s*(.*)$");
  private static final int MAX_LEFT = 600;

  private SpecialistReport() {}

  /** The task as the specialist receives it. */
  static String ask(String task) {
    return (task == null ? "" : task) + ASK;
  }

  /** Fills status, left and tools_used on {@code node}, and returns the answer without the two lines. */
  static String read(AgentResult result, ObjectNode node) {
    String text = result.text() == null ? "" : result.text();
    String status = null;
    String left = null;
    Matcher m = STATUS.matcher(text);
    int cut = -1;
    while (m.find()) {
      status = normal(m.group(1));
      cut = m.start();
    }
    if (cut >= 0) {
      Matcher l = LEFT.matcher(text);
      while (l.find()) {
        if (Math.abs(l.start() - cut) < 400) {
          left = l.group(1).strip();
          cut = Math.min(cut, l.start());
        }
      }
      // Only lines at the end are the report; one in the middle of the answer stays where it is.
      String after = text.substring(cut).replaceAll("(?im)^\\s*\\**(status|left)\\**\\s*:.*$", "").strip();
      if (after.isEmpty()) text = text.substring(0, cut).strip();
      else { status = null; left = null; }
    }
    if (left != null && (left.isEmpty() || left.toLowerCase(Locale.ROOT).matches("none\\.?|nothing\\.?|n/?a"))) {
      left = null;
    }
    if (left != null && left.length() > MAX_LEFT) left = left.substring(0, MAX_LEFT) + "…";

    // What the run itself says comes first: a stopped or cut-short run is never "done".
    if (result.error() != null) status = FAILED;
    else if (text.startsWith("STUCK:")) status = BLOCKED;
    else if (result.truncatedByBudget()) status = STOPPED.equals(status) ? STOPPED
        : (status == null || DONE.equals(status) ? PARTLY : status);
    else if (status == null) status = DONE;

    node.put("status", status);
    if (left != null) node.put("left", left);
    Set<String> tools = new LinkedHashSet<>();
    if (result.toolCallsMade() != null) {
      for (ToolCall c : result.toolCallsMade()) if (c != null && c.name() != null) tools.add(c.name());
    }
    if (!tools.isEmpty()) {
      var arr = node.putArray("tools_used");
      tools.stream().limit(20).forEach(arr::add);
    }
    return text;
  }

  private static String normal(String word) {
    String w = word.toLowerCase(Locale.ROOT);
    if (w.startsWith("partl") || w.startsWith("partial")) return PARTLY;
    if (w.equals("blocked") || w.equals("stuck")) return BLOCKED;
    return DONE;
  }
}
