package com.jizza.engine.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.connector.EgressGuard;
import com.jizza.engine.api.error.EgressBlockedException;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class GuardedMcpSessionsTest {

  private final AtomicInteger checks = new AtomicInteger();
  private final AtomicBoolean refuse = new AtomicBoolean();
  private final AtomicInteger calls = new AtomicInteger();

  private final EgressGuard guard = (target, declared) -> {
    checks.incrementAndGet();
    if (refuse.get()) throw new EgressBlockedException("Refused " + target.getHost());
  };

  private final McpSession inner = new McpSession() {
    @Override public List<McpSchema.Tool> listTools() { calls.incrementAndGet(); return List.of(); }
    @Override public McpSchema.CallToolResult callTool(String name, Map<String, Object> arguments) {
      calls.incrementAndGet();
      return null;
    }
    @Override public void close() {}
  };

  private McpSession open() {
    StaticListableBeanFactory beans = new StaticListableBeanFactory();
    beans.addBean("guard", guard);
    McpProperties.Server server = new McpProperties.Server();
    server.setId(UUID.randomUUID());
    server.setTransport(McpProperties.Transport.HTTP);
    server.setUrl("https://mcp.example.com/mcp");
    return new GuardedMcpSessions((name, s) -> inner, beans.getBeanProvider(EgressGuard.class))
        .open("added", server);
  }

  @Test
  void everyRequestPutsTheAddressThroughTheGuardAgain() {
    McpSession session = open();
    session.listTools();
    session.callTool("t", Map.of());
    assertThat(checks.get()).isEqualTo(3);
    assertThat(calls.get()).isEqualTo(2);
  }

  @Test
  void aServerWhoseAddressTurnsPrivateAfterOpeningIsNotCalled() {
    McpSession session = open();
    refuse.set(true);

    assertThatThrownBy(() -> session.callTool("t", Map.of())).isInstanceOf(EgressBlockedException.class);
    assertThat(calls.get()).isZero();
  }
}
