package com.jizza.engine.agents.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import org.junit.jupiter.api.Test;

class LoopGuardTest {

  private static ToolCall call(String name, String q) {
    return new ToolCall("id-" + Math.random(), name, Json.obj().put("q", q));
  }

  /** Runs one call through the guard the way BaseAgent does; returns what the model would see. */
  private static ToolResult step(LoopGuard g, ToolCall c, ToolResult real) {
    if (g.before(c) == LoopGuard.Verdict.STOP) return g.stoppedResult();
    return g.after(c, real);
  }

  @Test
  void theSameCallWithTheSameAnswerIsNoticedThenStopped() {
    LoopGuard g = new LoopGuard(true, 3, 4);
    ToolResult same = ToolResult.ok("nothing found");
    assertThat(step(g, call("calendar_search", "x"), same)).isEqualTo(same);
    assertThat(step(g, call("calendar_search", "x"), same)).isEqualTo(same);
    ToolResult third = step(g, call("calendar_search", "x"), same);
    assertThat(third.output().path("jizza_note").asText()).contains("3 times");
    assertThat(g.stopped()).isFalse();
    ToolResult fourth = step(g, call("calendar_search", "x"), same);
    assertThat(fourth.ok()).isFalse();
    assertThat(g.stopped()).isTrue();
    assertThat(g.plainMessage()).contains("calendar_search");
  }

  @Test
  void aChangingAnswerOrNewDetailsIsProgress() {
    LoopGuard g = new LoopGuard(true, 3, 4);
    for (int i = 0; i < 6; i++) step(g, call("search", "x"), ToolResult.ok("page " + i));
    for (int i = 0; i < 6; i++) step(g, call("search", "q" + i), ToolResult.ok("same"));
    assertThat(g.stopped()).isFalse();
  }

  @Test
  void argumentOrderDoesNotHideARepeat() {
    var a = new ToolCall("1", "t", Json.read("{\"a\":1,\"b\":{\"c\":2,\"d\":3}}"));
    var b = new ToolCall("2", "t", Json.read("{\"b\":{\"d\":3,\"c\":2},\"a\":1}"));
    assertThat(LoopGuard.signature(a)).isEqualTo(LoopGuard.signature(b));
  }

  @Test
  void theSameFailureIsStoppedOnTheThirdTry() {
    LoopGuard g = new LoopGuard(true, 3, 4);
    ToolResult fail = ToolResult.error("401 not signed in");
    assertThat(step(g, call("gmail_send", "x"), fail).error()).doesNotContain("[Jizza]");
    assertThat(step(g, call("gmail_send", "x"), fail).error()).contains("[Jizza]");
    assertThat(step(g, call("gmail_send", "x"), fail).error()).startsWith("Not run");
    assertThat(g.stopped()).isTrue();
  }

  @Test
  void aShortCircleOfCallsIsNoticedThenStopped() {
    LoopGuard g = new LoopGuard(true, 3, 4);
    ToolResult ra = ToolResult.ok("A");
    ToolResult rb = ToolResult.ok("B");
    String lastNote = null;
    for (int lap = 0; lap < 3; lap++) {
      step(g, call("open", "a"), ra);
      ToolResult r = step(g, call("read", "b"), rb);
      if (r.ok() && r.output().has("jizza_note")) lastNote = r.output().path("jizza_note").asText();
    }
    assertThat(lastNote).contains("circle");
    assertThat(g.stopped()).isFalse();
    assertThat(step(g, call("open", "a"), ra).ok()).isFalse();
    assertThat(g.stopped()).isTrue();
  }

  @Test
  void pollersGetMoreRoomAndAnOffGuardDoesNothing() {
    LoopGuard g = new LoopGuard(true, 3, 4);
    for (int i = 0; i < 7; i++) step(g, call("job_status", "x"), ToolResult.ok("running"));
    assertThat(g.stopped()).isFalse();
    LoopGuard off = new LoopGuard(false, 3, 4);
    for (int i = 0; i < 20; i++) step(off, call("t", "x"), ToolResult.ok("same"));
    assertThat(off.stopped()).isFalse();
  }
}
