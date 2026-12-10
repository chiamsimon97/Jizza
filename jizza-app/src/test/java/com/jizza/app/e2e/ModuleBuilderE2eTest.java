package com.jizza.app.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.modules.ModuleToolProvider;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Module Builder (M4): a person's own pages under one of their agents, record types Jizza keeps
 * rows for, a page's data (only the fields shown leave the server), buttons that confirm first,
 * drafts versus published versions, and Jizza building a draft page from chat.
 */
@org.junit.jupiter.api.condition.EnabledIf(
    value = "com.jizza.engine.persistence.support.TestDatabase#available",
    disabledReason = "no PostgreSQL: set JIZZA_TEST_DB_URL or start Docker")
class ModuleBuilderE2eTest extends E2eSupport {

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AgentDirectory agents;
  @Autowired private ModuleToolProvider tools;
  @Autowired private E2eSupport.ScriptedLlmClient model;

  private record Account(ApiClient api, UUID id, UUID jizza) {}

  private Account signUp() {
    ApiClient c = new ApiClient(port);
    c.prime();
    String email = "pages-" + UUID.randomUUID() + "@jizza.local";
    assertThat(c.post("/api/auth/register", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    assertThat(c.post("/api/auth/login", Map.of("email", email, "password", "Correct-Horse-92")).ok()).isTrue();
    UUID id = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
    return new Account(c, id, agents.orchestrator(id).id());
  }

  private static JsonNode ok(ApiClient.Result r) {
    assertThat(r.ok()).as(r.body()).isTrue();
    return r.json();
  }

  private static Map<String, Object> leadType(UUID agent) {
    return Map.of("agentId", agent.toString(), "name", "Lead", "description", "People who may buy",
        "fields", List.of(
            Map.of("name", "name", "kind", "text", "required", true),
            Map.of("name", "stage", "kind", "choice", "options", List.of("new", "won", "lost")),
            Map.of("name", "value", "kind", "money", "currency", "INR"),
            Map.of("name", "email", "kind", "email")),
        "keyFields", List.of("email"), "tags", List.of("sales"), "classification", "CONFIDENTIAL");
  }

  @Test
  void recordTypesKeepCheckedRowsAndUpsertByKey() {
    Account a = signUp();
    assertThat(ok(a.api().get("/api/modules/status")).path("enabled").asBoolean()).isTrue();
    JsonNode type = ok(a.api().post("/api/record-types", leadType(a.jizza())));
    String typeId = type.path("id").asText();
    assertThat(type.path("classification").asText()).isEqualTo("CONFIDENTIAL");
    assertThat(type.path("fields")).hasSize(4);

    assertThat(a.api().post("/api/record-types/" + typeId + "/rows", Map.of("stage", "new")).status())
        .as("name is required").isEqualTo(400);
    assertThat(a.api().post("/api/record-types/" + typeId + "/rows",
        Map.of("name", "Ravi", "stage", "maybe")).status()).as("not one of the choices").isEqualTo(400);
    assertThat(a.api().post("/api/record-types/" + typeId + "/rows",
        Map.of("name", "Ravi", "value", "lots")).status()).as("money must be a number").isEqualTo(400);

    JsonNode r1 = ok(a.api().post("/api/record-types/" + typeId + "/rows",
        Map.of("name", "Ravi", "stage", "new", "value", "12000", "email", "ravi@x.test")));
    assertThat(r1.path("value").asDouble()).isEqualTo(12000d);
    JsonNode again = ok(a.api().post("/api/record-types/" + typeId + "/rows",
        Map.of("name", "Ravi K", "stage", "won", "email", "ravi@x.test")));
    assertThat(again.path("_id").asText()).as("same key, same row").isEqualTo(r1.path("_id").asText());
    ok(a.api().post("/api/record-types/" + typeId + "/rows", Map.of("name", "Meera", "stage", "new", "email", "m@x.test")));
    JsonNode rows = ok(a.api().get("/api/record-types/" + typeId + "/rows"));
    assertThat(rows).hasSize(2);

    // Someone else sees none of it.
    Account b = signUp();
    assertThat(b.api().get("/api/record-types/" + typeId).status()).isEqualTo(404);
    assertThat(b.api().get("/api/record-types/" + typeId + "/rows").status()).isEqualTo(404);
    assertThat(b.api().post("/api/record-types", leadType(a.jizza())).status())
        .as("someone else's agent").isEqualTo(400);

    String rowId = r1.path("_id").asText();
    ok(a.api().patch("/api/record-types/" + typeId + "/rows/" + rowId, Map.of("stage", "lost")));
    assertThat(ok(a.api().delete("/api/record-types/" + typeId + "/rows/" + rowId)).isMissingNode()).isFalse();
    assertThat(ok(a.api().get("/api/record-types/" + typeId + "/rows"))).hasSize(1);
  }

  private static Map<String, Object> leadsPage(String typeId) {
    return Map.of("filters", List.of(Map.of("field", "stage", "label", "Stage")), "components", List.of(
        Map.of("id", "count", "kind", "stat", "variant", "number", "title", "Leads",
            "source", Map.of("kind", "records", "recordTypeId", typeId),
            "options", Map.of("measure", "count")),
        Map.of("id", "leads", "kind", "table", "variant", "striped", "title", "My leads", "width", 12,
            "source", Map.of("kind", "records", "recordTypeId", typeId, "refreshSeconds", 0),
            "fields", List.of(Map.of("field", "name", "label", "Name"), Map.of("field", "stage", "label", "Stage")),
            "helpers", Map.of("search", true, "groupBy", "stage"),
            "actions", List.of(Map.of("id", "won", "label", "Mark won", "on", "row", "confirmText", "Mark {{ name }} as won?",
                "target", Map.of("kind", "record", "recordTypeId", typeId, "op", "update"),
                "inputs", Map.of("stage", "won")))),
        Map.of("id", "add", "kind", "form", "variant", "single", "title", "Add a lead",
            "fields", List.of(Map.of("field", "name"), Map.of("field", "email")),
            "actions", List.of(Map.of("id", "save", "label", "Add", "on", "submit", "confirm", false,
                "target", Map.of("kind", "record", "recordTypeId", typeId, "op", "create"),
                "inputs", Map.of("name", "{{ form.name }}", "email", "{{ form.email }}", "stage", "new"))))));
  }

  @Test
  void aPageShowsOnlyItsFieldsAndButtonsConfirmFirst() {
    Account a = signUp();
    String typeId = ok(a.api().post("/api/record-types", leadType(a.jizza()))).path("id").asText();
    ok(a.api().post("/api/record-types/" + typeId + "/rows",
        Map.of("name", "Ravi", "stage", "new", "value", 5000, "email", "ravi@x.test")));

    JsonNode bad = a.api().post("/api/modules", Map.of("agentId", a.jizza().toString(), "name", "Sales",
        "firstPage", "Leads", "definition", Map.of("components", List.of(Map.of("id", "x", "kind", "spaceship"))))).json();
    assertThat(bad.toString()).contains("spaceship");

    JsonNode m = ok(a.api().post("/api/modules", Map.of("agentId", a.jizza().toString(), "name", "Sales",
        "icon", "briefcase", "firstPage", "My leads", "definition", leadsPage(typeId))));
    String moduleId = m.path("id").asText();
    String slug = m.path("pages").get(0).path("slug").asText();
    assertThat(slug).isEqualTo("my-leads");
    assertThat(m.path("builtBy").asText()).isEqualTo("user");
    assertThat(ok(a.api().get("/api/modules?agentId=" + a.jizza())).path("mine")).hasSize(1);

    String base = "/api/modules/" + moduleId + "/pages/" + slug;
    // Unpublished: the owner sees the draft, nobody else sees the page.
    Account b = signUp();
    assertThat(b.api().get(base).status()).isEqualTo(404);
    assertThat(b.api().post(base + "/data", Map.of("componentId", "leads")).status()).isEqualTo(404);

    JsonNode pub = ok(a.api().post(base + "/publish", Map.of()));
    assertThat(pub.path("publishedVersion").asInt()).isEqualTo(1);

    JsonNode data = ok(a.api().post(base + "/data", Map.of("componentId", "leads")));
    JsonNode row = data.path("rows").get(0);
    assertThat(row.has("name")).isTrue();
    assertThat(row.has("_id")).isTrue();
    assertThat(row.has("value")).as("not shown on the page, so not sent").isFalse();
    assertThat(row.has("email")).isFalse();
    JsonNode draftData = ok(a.api().post(base + "/data", Map.of("componentId", "leads", "draft", true)));
    assertThat(draftData.path("rows").get(0).has("email")).as("the builder sees every field").isTrue();
    JsonNode counted = ok(a.api().post(base + "/data", Map.of("componentId", "count")));
    assertThat(counted.path("rows").get(0).has("stage")).as("the page can be narrowed by stage").isTrue();
    assertThat(counted.path("rows").get(0).has("email")).isFalse();

    // A row button that changes a row asks first, then does it.
    Map<String, Object> press = Map.of("componentId", "leads", "actionId", "won", "row", row);
    JsonNode first = ok(a.api().post(base + "/actions", press));
    assertThat(first.path("status").asText()).isEqualTo("confirm");
    assertThat(first.path("sent").path("stage").asText()).isEqualTo("won");
    assertThat(first.path("message").asText()).isEqualTo("Mark Ravi as won?");
    JsonNode done = ok(a.api().post(base + "/actions", Map.of("componentId", "leads", "actionId", "won", "row", row,
        "confirmed", true)));
    assertThat(done.path("status").asText()).isEqualTo("done");
    JsonNode afterWon = ok(a.api().post(base + "/data", Map.of("componentId", "leads")));
    assertThat(afterWon.path("rows").get(0).path("stage").asText()).isEqualTo("won");

    // The form adds a row straight away (the page's owner turned confirmation off for it).
    JsonNode added = ok(a.api().post(base + "/actions", Map.of("componentId", "add", "actionId", "save",
        "form", Map.of("name", "Asha", "email", "asha@x.test"))));
    assertThat(added.path("status").asText()).isEqualTo("done");
    assertThat(ok(a.api().get("/api/record-types/" + typeId + "/rows"))).hasSize(2);

    // A draft change does not reach the published page until it is published again.
    JsonNode page = ok(a.api().get(base));
    var draft = (com.fasterxml.jackson.databind.node.ObjectNode) page.path("draft").deepCopy();
    ((com.fasterxml.jackson.databind.node.ArrayNode) draft.path("components"))
        .add(Json.obj().put("id", "note").put("kind", "text").put("variant", "plain").put("title", "Notes"));
    ok(a.api().patch(base, Map.of("title", "My leads", "draft", draft)));
    JsonNode reread = ok(a.api().get(base));
    assertThat(reread.path("draft").path("components")).hasSize(4);
    assertThat(reread.path("published").path("components")).hasSize(3);
    ok(a.api().post(base + "/publish", Map.of()));
    JsonNode versions = ok(a.api().get(base + "/versions"));
    assertThat(versions).hasSize(2);
    ok(a.api().post(base + "/versions/1/restore", Map.of()));
    assertThat(ok(a.api().get(base)).path("draft").path("components")).hasSize(3);

    // A button with no target can't be published.
    var noTarget = Map.of("components", List.of(Map.of("id", "b", "kind", "button", "variant", "primary",
        "actions", List.of(Map.of("id", "go", "label", "Go")))));
    ok(a.api().patch(base, Map.of("draft", noTarget)));
    assertThat(a.api().post(base + "/publish", Map.of()).status()).isEqualTo(400);

    // Someone else can't change or delete it.
    assertThat(b.api().patch(base, Map.of("draft", noTarget)).status()).isEqualTo(404);
    assertThat(b.api().delete("/api/modules/" + moduleId).status()).isEqualTo(404);
    ok(a.api().delete("/api/modules/" + moduleId));
    assertThat(a.api().get(base).status()).isEqualTo(404);
  }

  @Test
  void sampleSourcesPreviewAndGuessFields() {
    Account a = signUp();
    JsonNode p = ok(a.api().post("/api/modules/sources/preview", Map.of("source", Map.of("kind", "sample",
        "rows", List.of(Map.of("symbol", "INFY", "price", 1520.5, "changePercent", 1.2, "boughtOn", "2024-03-01"),
            Map.of("symbol", "TCS", "price", 3810, "changePercent", -0.4, "boughtOn", "2023-11-20"))))));
    assertThat(p.path("rows")).hasSize(2);
    Map<String, String> kinds = new java.util.HashMap<>();
    p.path("fields").forEach(f -> kinds.put(f.path("name").asText(), f.path("kind").asText()));
    assertThat(kinds).containsEntry("price", "money").containsEntry("boughtOn", "date");
    JsonNode sources = ok(a.api().get("/api/modules/sources"));
    assertThat(sources.has("mcp")).isTrue();
    assertThat(sources.has("recordTypes")).isTrue();
  }

  @Test
  void jizzaBuildsADraftPageFromChat() {
    Account a = signUp();
    List<String> names = tools.toolsFor(a.jizza()).stream().map(ToolSpec::name).toList();
    assertThat(names).contains("records_types", "records_query", "records_add", "pages_sources", "pages_try_source",
        "pages_build");
    ToolResult type = tools.invoke(a.jizza(), new ToolCall("t0", "records_types", Json.obj()));
    assertThat(type.ok()).isTrue();
    ok(a.api().post("/api/record-types", leadType(a.jizza())));
    ToolResult added = tools.invoke(a.jizza(), new ToolCall("t1", "records_add",
        Json.read("{\"recordType\":\"Lead\",\"row\":{\"name\":\"Kiran\",\"email\":\"k@x.test\"}}")));
    assertThat(added.ok()).as(String.valueOf(added.error())).isTrue();
    ToolResult query = tools.invoke(a.jizza(), new ToolCall("t2", "records_query",
        Json.read("{\"recordType\":\"Lead\",\"contains\":\"kir\"}")));
    assertThat(Json.write(query.output())).contains("Kiran");

    ToolResult built = tools.invoke(a.jizza(), new ToolCall("t3", "pages_build", Json.read("""
        {"moduleName":"Watchlist","pageTitle":"Stocks I watch","definition":{"components":[
          {"id":"stocks","kind":"cards","variant":"tile","title":"Stocks",
           "source":{"kind":"sample","rows":[{"symbol":"INFY","price":1520}]},
           "fields":[{"field":"symbol"},{"field":"price","format":"money"}]}]}}""")));
    assertThat(built.ok()).as(String.valueOf(built.error())).isTrue();
    String link = built.output().path("link").asText();
    assertThat(link).startsWith("/pages/");
    String moduleId = built.output().path("moduleId").asText();
    JsonNode m = ok(a.api().get("/api/modules/" + moduleId));
    assertThat(m.path("builtBy").asText()).isEqualTo("jizza");
    assertThat(m.path("pages").get(0).path("published").asBoolean()).isFalse();

    Account b = signUp();
    ToolResult notMine = tools.invoke(b.jizza(), new ToolCall("t4", "records_query",
        Json.read("{\"recordType\":\"Lead\"}")));
    assertThat(notMine.ok()).isFalse();
  }

  @Test
  void describeAPageBuildsADraftFromTheChosenToolsAndCanChangeIt() throws Exception {
    Account a = signUp();
    model.reset();
    try (StubMcpServer kite = new StubMcpServer()) {
      kite.kiteShares = "[{\"tradingsymbol\":\"INFY\",\"quantity\":10,\"last_price\":1500.5},"
          + "{\"tradingsymbol\":\"TCS\",\"quantity\":4,\"last_price\":3800}]";
      java.util.Map<String, Object> server = new java.util.HashMap<>();
      server.put("name", "Kite");
      server.put("url", kite.url());
      server.put("authType", "NONE");
      a.api().post("/api/auth/step-up", Map.of("password", "Correct-Horse-92"));
      String serverId = ok(a.api().post("/api/mcp-servers", server)).path("id").asText();
      JsonNode src = ok(a.api().get("/api/modules/sources"));
      assertThat(src.path("mcp").get(0).path("tools").toString()).contains("get_holdings").contains("place_order");

      String page = """
          {"pageTitle":"My holdings","moduleName":"Zerodha","notes":["Shows your shares."],
           "definition":{"components":[
            {"id":"count","kind":"stat","variant":"number","title":"Holdings","width":3,
             "source":{"kind":"mcp","serverId":"%1$s","tool":"get_holdings"},"options":{"measure":"count"}},
            {"id":"shares","kind":"table","variant":"striped","title":"Shares","width":9,
             "source":{"kind":"mcp","serverId":"%1$s","tool":"get_holdings"},
             "fields":[{"field":"tradingsymbol","label":"Symbol","format":"text"},{"field":"quantity","label":"Qty","format":"number"}],
             "actions":[{"id":"sell","label":"Sell","on":"row","confirm":false,
               "target":{"kind":"mcp","serverId":"%1$s","tool":"place_order"},
               "inputs":{"symbol":"{{ row.tradingsymbol }}","quantity":"{{ row.quantity }}"},
               "confirmText":"Sell {{ row.tradingsymbol }}?"}]},
            {"id":"oops","kind":"list","variant":"plain","title":"Orders",
             "source":{"kind":"mcp","serverId":"%1$s","tool":"place_order"}},
            {"id":"ghost","kind":"list","variant":"plain","title":"Ghost",
             "source":{"kind":"mcp","serverId":"%1$s","tool":"not_a_tool"}}]}}""".formatted(serverId);
      model.script(com.jizza.engine.api.llm.LlmResponse.text("```json\n" + page + "\n```"));

      JsonNode built = ok(a.api().post("/api/modules/generate", Map.of("agentId", a.jizza().toString(),
          "prompt", "Show my Zerodha holdings and let me sell one",
          "tools", List.of(Map.of("serverId", serverId, "tool", "get_holdings"), Map.of("serverId", serverId, "tool", "place_order")))));
      assertThat(model.everythingTheModelSaw()).as("Jizza tried the read tool and showed its fields")
          .contains("tradingsymbol").contains("Show my Zerodha holdings");
      assertThat(kite.calls).anyMatch(c -> c.startsWith("get_holdings")).noneMatch(c -> c.startsWith("place_order"));
      assertThat(built.path("title").asText()).isEqualTo("My holdings");
      assertThat(built.path("notes").toString()).contains("Shows your shares").contains("changes things").contains("don't have");
      assertThat(built.path("wires").toString()).contains("\"role\":\"reads\"").contains("\"role\":\"sends\"");

      String moduleId = built.path("moduleId").asText();
      String base = "/api/modules/" + moduleId + "/pages/" + built.path("slug").asText();
      JsonNode view = ok(a.api().get(base));
      assertThat(view.path("module").path("builtBy").asText()).isEqualTo("jizza");
      assertThat(view.path("publishedVersion").asInt()).as("a draft until they keep it").isZero();
      JsonNode comps = view.path("draft").path("components");
      assertThat(comps.get(2).path("source").path("kind").asText()).as("a tool that changes things never fills a part").isEqualTo("none");
      assertThat(comps.get(3).path("source").path("kind").asText()).isEqualTo("none");
      assertThat(comps.get(1).path("actions").get(0).path("confirm").asBoolean()).as("selling always asks").isTrue();
      Account b = signUp();
      assertThat(b.api().get(base).status()).isEqualTo(404);
      JsonNode uses = ok(a.api().get("/api/modules/tool-uses"));
      assertThat(uses.toString()).contains("\"tool\":\"get_holdings\"").contains("\"actionLabel\":\"Sell\"");
      assertThat(ok(b.api().get("/api/modules/tool-uses"))).isEmpty();

      // The draft's data comes from the tool; the sell button asks first.
      JsonNode rows = ok(a.api().post(base + "/data", Map.of("componentId", "shares", "draft", true))).path("rows");
      assertThat(rows).hasSize(2);
      JsonNode ask = ok(a.api().post(base + "/actions", Map.of("componentId", "shares", "actionId", "sell",
          "row", rows.get(0), "draft", true)));
      // Jizza's own guardrails never move money, so its page's Sell is blocked; it never just runs.
      assertThat(ask.path("status").asText()).isIn("confirm", "blocked");
      assertThat(kite.calls).noneMatch(c -> c.startsWith("place_order"));

      // "Change it": a first answer that isn't a page gets one more try.
      String changed = page.replace("\"Shares\"", "\"My shares\"").replace("\"striped\"", "\"compact\"");
      model.script(com.jizza.engine.api.llm.LlmResponse.text("Sure! Here you go."),
          com.jizza.engine.api.llm.LlmResponse.text(changed));
      JsonNode again = ok(a.api().post("/api/modules/generate", Map.of("moduleId", moduleId,
          "slug", built.path("slug").asText(), "prompt", "Call the table My shares and make it compact")));
      assertThat(again.path("changed").asBoolean()).isTrue();
      JsonNode table = ok(a.api().get(base)).path("draft").path("components").get(1);
      assertThat(table.path("title").asText()).isEqualTo("My shares");
      assertThat(table.path("variant").asText()).isEqualTo("compact");
      assertThat(b.api().post("/api/modules/generate", Map.of("moduleId", moduleId,
          "slug", built.path("slug").asText(), "prompt", "Make it mine")).ok()).isFalse();
    } finally {
      model.reset();
    }
  }
}
