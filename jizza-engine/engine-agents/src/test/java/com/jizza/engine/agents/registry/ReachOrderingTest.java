package com.jizza.engine.agents.registry;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.reach.AppWay;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.reach.ReachPins;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReachOrderingTest {

  private static final UUID AGENT = UUID.randomUUID();
  private static final UUID OWNER = UUID.randomUUID();

  /** A provider whose tools all reach one app one way. */
  private record Fake(String app, ReachMethod method) implements ToolProvider {
    public List<ToolSpec> toolsFor(UUID agentId) { return List.of(); }
    public boolean supports(UUID agentId, String toolName) { return false; }
    public ToolResult invoke(UUID agentId, ToolCall call) { return ToolResult.error("no"); }
    @Override public Optional<AppWay> appWay(UUID agentId, String toolName) {
      return Optional.of(new AppWay(app, "Zoho", method));
    }
  }

  private static ToolSpec tool(String name) {
    return new ToolSpec(name, "Does " + name, null);
  }

  private static List<ToolSpec> run(ReachPins pins) {
    ToolProvider mcp = new Fake("zoho.com", ReachMethod.MCP);
    ToolProvider api = new Fake("zoho.com", ReachMethod.API);
    ToolProvider plain = new ToolProvider() {
      public List<ToolSpec> toolsFor(UUID agentId) { return List.of(); }
      public boolean supports(UUID agentId, String toolName) { return false; }
      public ToolResult invoke(UUID agentId, ToolCall call) { return ToolResult.error("no"); }
    };
    Map<String, ToolProvider> owner = new LinkedHashMap<>();
    owner.put("mcp_zoho__find", mcp);
    owner.put("zoho_create", api);
    owner.put("remember", plain);
    return ReachOrdering.apply(AGENT, OWNER,
        List.of(tool("mcp_zoho__find"), tool("zoho_create"), tool("remember")), owner, pins);
  }

  @Test
  void twoWaysIntoOneAppAreToldTheirPlace() {
    List<ToolSpec> out = run(null);
    assertThat(out).hasSize(3);
    assertThat(out.get(0).description()).contains("Way 1 of 2 into Zoho (MCP connector)");
    assertThat(out.get(1).description()).contains("Way 2 of 2 into Zoho (API connector)")
        .contains("only when the MCP connector way has no tool");
    assertThat(out.get(2).description()).isEqualTo("Does remember");
  }

  @Test
  void aPinPutsItsWayFirst() {
    List<ToolSpec> out = run((u, k) -> Optional.of(new ReachPins.Pin(ReachMethod.API, false)));
    assertThat(out.get(1).description()).contains("Way 1 of 2 into Zoho (API connector)");
    assertThat(out.get(0).description()).contains("Way 2 of 2");
  }

  @Test
  void anExclusivePinWithholdsTheOtherWays() {
    List<ToolSpec> out = run((u, k) -> Optional.of(new ReachPins.Pin(ReachMethod.API, true)));
    assertThat(out).extracting(ToolSpec::name).containsExactly("zoho_create", "remember");
    assertThat(out.get(0).description()).isEqualTo("Does zoho_create");
  }

  @Test
  void aSingleWayIsLeftAsItIs() {
    ToolProvider mcp = new Fake("zoho.com", ReachMethod.MCP);
    List<ToolSpec> out = ReachOrdering.apply(AGENT, OWNER, List.of(tool("mcp_zoho__find")),
        Map.of("mcp_zoho__find", mcp), null);
    assertThat(out.get(0).description()).isEqualTo("Does mcp_zoho__find");
  }
}
