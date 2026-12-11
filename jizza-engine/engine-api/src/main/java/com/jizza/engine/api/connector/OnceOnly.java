package com.jizza.engine.api.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.tool.ToolResult;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Exactly-once for actions that change something outside Jizza (R31, G24): an email sent before a
 * crash is not sent again when the work resumes. API tools, MCP tools and device actions all go
 * through the same record ({@code idempotency_keys}), keyed by where the call came from: a run's
 * step, or a chat's tool call.
 */
public interface OnceOnly {

  /**
   * @return a result to return immediately (a replay of a finished call, a conflict, or a call
   *         already in flight), or empty when the caller now owns the key and should proceed.
   */
  Optional<ToolResult> claim(IdempotencyKey key, String tool, String fingerprint);

  /** Records how the owned call ended; a failed call may be tried again. */
  void release(IdempotencyKey key, boolean ok, JsonNode output);

  /** What {@link #once} did: ran the action now, or handed back what an earlier run returned. */
  record Ran(ToolResult result, boolean replayed) {}

  /**
   * Runs {@code action} unless this key already finished it. A null key runs it unguarded. The key
   * is released even when the action throws, so a crash inside the call can be retried.
   */
  default Ran once(IdempotencyKey key, String tool, String fingerprint, Supplier<ToolResult> action) {
    if (key == null) return new Ran(action.get(), false);
    Optional<ToolResult> earlier = claim(key, tool, fingerprint);
    if (earlier.isPresent()) return new Ran(earlier.get(), earlier.get().ok());
    ToolResult result;
    try {
      result = action.get();
    } catch (RuntimeException e) {
      release(key, false, null);
      throw e;
    }
    release(key, result.ok(), result.ok() ? result.output() : null);
    return new Ran(result, false);
  }
}
