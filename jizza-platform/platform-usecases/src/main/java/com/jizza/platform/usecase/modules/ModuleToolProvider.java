package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.autonomy.ActionTypeSource;
import com.jizza.engine.api.dto.AgentDto;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The Module Builder's tools for every agent: read and add rows of the person's record types (so an
 * agent understands the data behind its pages), and build a page from a sentence. A page an agent
 * builds is a draft marked "Built by Jizza" until the person keeps (publishes) it; nothing it builds
 * runs anything by itself.
 */
@Component
public class ModuleToolProvider implements ToolProvider, ActionTypeSource {

  static final String TYPES = "records_types";
  static final String QUERY = "records_query";
  static final String ADD = "records_add";
  static final String SOURCES = "pages_sources";
  static final String TRY = "pages_try_source";
  static final String BUILD = "pages_build";
  static final Set<String> ALL = Set.of(TYPES, QUERY, ADD, SOURCES, TRY, BUILD);

  private final ModuleUseCase modules;
  private final ModuleDataUseCase data;
  private final RecordRows records;
  private final AgentDirectory agents;
  private final boolean enabled;

  public ModuleToolProvider(ModuleUseCase modules, ModuleDataUseCase data, RecordRows records, AgentDirectory agents,
                            @Value("${jizza.modules.enabled:false}") boolean enabled) {
    this.modules = modules;
    this.data = data;
    this.records = records;
    this.agents = agents;
    this.enabled = enabled;
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    if (!enabled || owner(agentId).isEmpty()) return List.of();
    return List.of(
        new ToolSpec(TYPES, "List the person's record types: the kinds of data their pages show (fields, kinds, "
            + "units, which fields make a row unique) and how many rows Jizza keeps for each.", schema("{}", List.of()), false, true),
        new ToolSpec(QUERY, "Read rows of one of the person's record types that Jizza keeps. Filter with 'where' "
            + "(field equals value) and 'contains' (text anywhere). Use this to answer questions about data on their pages.",
            schema("""
                {"recordType":{"type":"string","description":"The record type's name or id"},
                 "where":{"type":"object","description":"Field name to the exact value it must have"},
                 "contains":{"type":"string"},"limit":{"type":"integer"}}""", List.of("recordType")), false, true),
        new ToolSpec(ADD, "Add a row to one of the person's record types that Jizza keeps (data that comes from no "
            + "tool, such as a car service log). A row with the same key fields as an existing one updates it.",
            schema("""
                {"recordType":{"type":"string","description":"The record type's name or id"},
                 "row":{"type":"object","description":"Field name to value"}}""", List.of("recordType", "row")), false, true),
        new ToolSpec(SOURCES, "Before building a page: the person's connectors and tools that can feed a page "
            + "(only tools marked Read can show data), their record types, workflows and existing pages.",
            schema("{}", List.of()), false, true),
        new ToolSpec(TRY, "Run a data source once to learn its fields: returns the lists found in the output, "
            + "the field names with guessed kinds, and 3 sample rows. source = {kind: mcp|api|records, serverId, tool, "
            + "serviceId, actionId, recordTypeId, args, path}.", schema("""
                {"source":{"type":"object"}}""", List.of("source")), false, true),
        new ToolSpec(BUILD, """
            Build a page for the person from fixed components (no code). Creates a draft marked Built by Jizza \
            that the person reviews and keeps; it shows nothing to anyone else and runs nothing by itself. \
            definition = {components:[{id, kind, variant, title, width (1-12), source, fields:[{field,label,format}], \
            helpers:{search, filters:[field], groupBy, sort:{field,dir}}, options, actions:[{id,label,on,style,target,inputs,confirm}]}]}. \
            kinds and variants: list(plain|avatar|badge|two-line|timeline), table(compact|comfortable|striped|borderless), \
            cards(tile|media|stat|compact), kanban(plain|counts; options.statusField), calendar(agenda|month; options.dateField), \
            tree(indented|outline; options.idField,parentField), detail(two-column|sections|single), form(single|steps|inline; \
            fields with format, submit action on:'submit'), keyvalue(plain|boxed), stat(number|ring|meter; options.valueField, \
            options.agg sum|avg|count|min|max|first, options.target), chart(line|area|bar|hbar|donut; options.xField, options.yField, \
            options.agg), button, alert(info|warning|danger|success; options.field, op, value, message), text(plain|callout; \
            options.content), section, filterbar. formats: text, number, money, percent, date, datetime, relative, boolean, url, \
            email, badge, image. action target kinds: mcp{serverId,tool}, api{serviceId,actionId}, workflow{workflowId}, \
            record{recordTypeId, op create|update|delete}; inputs map the tool's input names to {{ row.field }} or \
            {{ form.field }}. Anything that changes something outside Jizza always asks the person to confirm.""",
            schema("""
                {"agentKey":{"type":"string","description":"Which agent owns the page: finance, health, professional, a custom agent's key, or empty for this agent"},
                 "moduleId":{"type":"string","description":"Add the page to this existing module instead of a new one"},
                 "moduleName":{"type":"string"},"pageTitle":{"type":"string"},
                 "definition":{"type":"object"}}""", List.of("pageTitle", "definition")), false, true));
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return enabled && ALL.contains(toolName);
  }

  @Override
  public Optional<ActionType> actionTypeOf(UUID agentId, String toolRef) {
    if (!ALL.contains(toolRef)) return Optional.empty();
    return Optional.of(ADD.equals(toolRef) || BUILD.equals(toolRef) ? ActionType.DRAFT : ActionType.READ);
  }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<UUID> user = owner(agentId);
    if (!enabled || user.isEmpty()) return ToolResult.error("Pages are not available here");
    UUID userId = user.get();
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    try {
      return switch (call.name()) {
        case TYPES -> ToolResult.ok(Json.mapper().valueToTree(records.types(userId)));
        case QUERY -> query(userId, args);
        case ADD -> ToolResult.ok(records.add(userId, type(userId, args.path("recordType").asText("")), args.path("row")));
        case SOURCES -> ToolResult.ok(sources(userId));
        case TRY -> tryIt(userId, args.path("source"));
        case BUILD -> build(userId, agentId, args);
        default -> ToolResult.error("Unknown tool " + call.name());
      };
    } catch (JizzaException e) {
      return ToolResult.error(e.getMessage());
    }
  }

  private ToolResult query(UUID userId, JsonNode args) {
    UUID typeId = type(userId, args.path("recordType").asText(""));
    ArrayNode rows = records.listAsJson(userId, typeId);
    ArrayNode out = Json.mapper().createArrayNode();
    String contains = args.path("contains").asText("").toLowerCase(Locale.ROOT);
    int limit = Math.max(1, Math.min(200, args.path("limit").asInt(50)));
    for (JsonNode r : rows) {
      boolean ok = true;
      JsonNode where = args.path("where");
      if (where.isObject()) for (var e : where.properties()) {
        if (!r.path(e.getKey()).asText("").equalsIgnoreCase(e.getValue().asText(""))) ok = false;
      }
      if (ok && !contains.isEmpty() && !Json.write(r).toLowerCase(Locale.ROOT).contains(contains)) ok = false;
      if (ok) out.add(r);
      if (out.size() >= limit) break;
    }
    ObjectNode res = Json.obj();
    res.put("total", rows.size());
    res.set("rows", out);
    return ToolResult.ok(res);
  }

  private JsonNode sources(UUID userId) {
    ModuleDataUseCase.Sources s = data.sources(userId);
    ObjectNode out = Json.obj();
    ArrayNode mcp = out.putArray("mcp");
    s.mcp().forEach(server -> {
      ObjectNode o = mcp.addObject();
      o.put("serverId", server.serverId().toString()).put("name", server.name()).put("ready", server.ready());
      ArrayNode tools = o.putArray("tools");
      server.tools().forEach(t -> tools.addObject().put("tool", t.name()).put("label", t.label())
          .put("reads", t.reads()).put("actionType", t.actionType()));
    });
    ArrayNode api = out.putArray("api");
    s.api().forEach(svc -> {
      ObjectNode o = api.addObject();
      o.put("serviceId", svc.serviceId().toString()).put("name", svc.name());
      ArrayNode acts = o.putArray("actions");
      svc.actions().forEach(a -> acts.addObject().put("actionId", a.actionId().toString()).put("label", a.label()).put("reads", a.reads()));
    });
    out.set("recordTypes", Json.mapper().valueToTree(s.recordTypes()));
    out.set("workflows", Json.mapper().valueToTree(s.workflows()));
    out.set("modules", Json.mapper().valueToTree(modules.list(userId, null).mine().stream()
        .map(m -> Json.obj().put("moduleId", m.id().toString()).put("name", m.name()).put("agent", m.agentName())).toList()));
    return out;
  }

  private ToolResult tryIt(UUID userId, JsonNode source) {
    ModuleDataUseCase.Preview p = data.preview(userId, source);
    ObjectNode out = Json.obj();
    out.put("path", p.path());
    out.set("lists", Json.mapper().valueToTree(p.lists()));
    out.set("fields", Json.mapper().valueToTree(p.fields()));
    out.set("sample", Json.mapper().valueToTree(p.rows().stream().limit(3).toList()));
    out.put("rows", p.rows().size());
    return ToolResult.ok(out);
  }

  private ToolResult build(UUID userId, UUID callingAgent, JsonNode args) {
    UUID agentId = callingAgent;
    String key = args.path("agentKey").asText("");
    if (!key.isBlank()) agentId = agents.byKey(userId, key).map(AgentDto::id).orElse(callingAgent);
    JsonNode def = PageDefinitions.check(args.path("definition"), false);
    String title = args.path("pageTitle").asText("New page");
    ModuleUseCase.PageView page;
    String moduleIdText = args.path("moduleId").asText("");
    if (!moduleIdText.isBlank()) {
      UUID moduleId = ModuleDataUseCase.uuid(moduleIdText, "module");
      page = modules.addPage(userId, moduleId, new ModuleUseCase.SavePage(title, null, def));
    } else {
      ModuleUseCase.ModuleView m = modules.create(userId, new ModuleUseCase.CreateModule(agentId,
          args.path("moduleName").asText(title), null, null, title, def), "jizza");
      page = modules.page(userId, m.id(), m.pages().get(0).slug());
    }
    ObjectNode out = Json.obj();
    out.put("moduleId", page.moduleId().toString());
    out.put("page", page.slug());
    out.put("link", "/pages/" + page.moduleId() + "/" + page.slug());
    out.put("status", "draft");
    out.put("tellThePerson", "The page is a draft. Give them the link: there they can Keep it (publish), change it in the "
        + "builder, or ask you for changes. List every button that changes something outside Jizza.");
    try {
      PageDefinitions.check(def, true);
    } catch (JizzaException e) {
      out.put("notReadyToKeep", e.getMessage());
    }
    return ToolResult.ok(out);
  }

  private UUID type(UUID userId, String nameOrId) {
    try {
      return UUID.fromString(nameOrId);
    } catch (IllegalArgumentException e) {
      return records.types(userId).stream().filter(t -> t.name().equalsIgnoreCase(nameOrId.strip())).findFirst()
          .map(RecordRows.TypeView::id)
          .orElseThrow(() -> new com.jizza.engine.api.error.ValidationException("No record type is called '" + nameOrId + "'"));
    }
  }

  private Optional<UUID> owner(UUID agentId) {
    return agents.byId(agentId).map(AgentDto::userId);
  }

  private static JsonNode schema(String props, List<String> required) {
    ObjectNode s = Json.obj();
    s.put("type", "object");
    s.set("properties", Json.read(props));
    ArrayNode req = s.putArray("required");
    required.forEach(req::add);
    return s;
  }
}
