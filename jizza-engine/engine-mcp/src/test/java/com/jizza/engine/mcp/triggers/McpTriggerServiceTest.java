package com.jizza.engine.mcp.triggers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.util.Json;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class McpTriggerServiceTest {

  @Test
  void findsTheListWhereverTheAnswerKeepsIt() {
    JsonNode wrapped = Json.read("{\"messages\":[{\"id\":\"a\"},{\"id\":\"b\"}],\"count\":2}");
    assertThat(McpTriggerService.items(wrapped, null)).hasSize(2);
    assertThat(McpTriggerService.items(Json.read("{\"data\":{\"items\":[1,2,3]}}"), "data.items")).hasSize(3);
    assertThat(McpTriggerService.items(Json.read("[{\"id\":1}]"), "")).hasSize(1);
    assertThatThrownBy(() -> McpTriggerService.items(Json.read("{\"a\":[1],\"b\":[2]}"), null))
        .isInstanceOf(ValidationException.class).hasMessageContaining("set where the list is");
  }

  @Test
  void onlyItemsNotSeenBeforeCountAsNew() {
    List<JsonNode> items = List.of(Json.read("{\"id\":\"a\"}"), Json.read("{\"id\":\"b\"}"),
        Json.read("{\"meta\":{\"key\":\"c\"}}"));
    assertThat(McpTriggerService.unseen(List.of("a"), items, null)).hasSize(1);
    assertThat(McpTriggerService.unseen(List.of(), items, "meta.key")).hasSize(1);
    var remembered = McpTriggerService.remember(List.of("x", "a"), items, null);
    assertThat(remembered.toString()).isEqualTo("[\"x\",\"a\",\"b\"]");
  }

  @Test
  void onlyAToolThatOnlyReadsCanBeCheckedOnATimer() {
    McpServerDto server = server(tool("list_messages", ActionType.READ), tool("send_message", ActionType.SEND));
    assertThat(McpTriggerService.readOnlyTool(server, "mcp_mail__list_messages")).isEqualTo("list_messages");
    assertThatThrownBy(() -> McpTriggerService.readOnlyTool(server, "send_message"))
        .isInstanceOf(ValidationException.class).hasMessageContaining("changes something");
    assertThatThrownBy(() -> McpTriggerService.readOnlyTool(server, "nope"))
        .isInstanceOf(ValidationException.class);
  }

  private static McpToolDto tool(String name, ActionType type) {
    return new McpToolDto(name, "mcp_mail__" + name, null, null, null, true, type, false, null, null, null);
  }

  private static McpServerDto server(McpToolDto... tools) {
    return new McpServerDto(UUID.randomUUID(), UUID.randomUUID(), null, "Mail", "mail", "https://x", null,
        null, false, true, true, List.of("*"), false, "connected", null, null, null, List.of(tools),
        null, null, null, null);
  }
}
