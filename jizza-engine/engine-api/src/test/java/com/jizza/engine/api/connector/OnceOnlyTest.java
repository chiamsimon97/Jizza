package com.jizza.engine.api.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OnceOnlyTest {

  /** idempotency_keys in memory: finished calls replay, failed ones may run again. */
  static final class Memory implements OnceOnly {
    final Map<String, Boolean> state = new HashMap<>();
    final Map<String, JsonNode> outputs = new HashMap<>();
    @Override public Optional<ToolResult> claim(IdempotencyKey key, String tool, String fingerprint) {
      Boolean done = state.get(key.key());
      if (Boolean.TRUE.equals(done)) return Optional.of(ToolResult.ok(outputs.get(key.key())));
      state.put(key.key(), false);
      return Optional.empty();
    }
    @Override public void release(IdempotencyKey key, boolean ok, JsonNode output) {
      if (ok) { state.put(key.key(), true); outputs.put(key.key(), output); } else state.remove(key.key());
    }
  }

  private final IdempotencyKey key = IdempotencyKey.of(UUID.randomUUID(), "run:1:send");

  @Test
  void aFinishedActionIsHandedBackNotRunAgain() {
    Memory memory = new Memory();
    AtomicInteger sent = new AtomicInteger();
    var first = memory.once(key, "send", "f", () -> {
      sent.incrementAndGet();
      return ToolResult.ok(Json.obj().put("id", "m1"));
    });
    var second = memory.once(key, "send", "f", () -> {
      sent.incrementAndGet();
      return ToolResult.ok(Json.obj());
    });

    assertThat(sent).hasValue(1);
    assertThat(first.replayed()).isFalse();
    assertThat(second.replayed()).isTrue();
    assertThat(second.result().output().path("id").asText()).isEqualTo("m1");
  }

  @Test
  void anActionThatThrewCanBeTriedAgain() {
    Memory memory = new Memory();
    assertThatThrownBy(() -> memory.once(key, "send", "f", () -> {
      throw new IllegalStateException("crash");
    })).hasMessage("crash");
    var retry = memory.once(key, "send", "f", () -> ToolResult.ok(Json.obj()));
    assertThat(retry.replayed()).isFalse();
    assertThat(retry.result().ok()).isTrue();
  }

  @Test
  void noKeyRunsUnguarded() {
    AtomicInteger runs = new AtomicInteger();
    Memory memory = new Memory();
    memory.once(null, "read", "f", () -> { runs.incrementAndGet(); return ToolResult.ok(Json.obj()); });
    memory.once(null, "read", "f", () -> { runs.incrementAndGet(); return ToolResult.ok(Json.obj()); });
    assertThat(runs).hasValue(2);
    assertThat(memory.state).isEmpty();
  }
}
