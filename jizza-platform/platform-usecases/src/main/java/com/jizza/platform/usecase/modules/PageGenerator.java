package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.llm.CostAccountant;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * "Describe a page": the person writes what they want and picks the connector tools; Jizza tries
 * the read tools to learn their fields, asks the model for a page definition from the fixed
 * components, checks every tool it names, and saves the result as a draft for the person to
 * review. Nothing is published and nothing runs by itself. The same call can also change the draft
 * of a page the person is building ("make the chart a donut").
 */
@Service
public class PageGenerator {

  /** At most this many tools go to the model, and this many read tools are tried for their fields. */
  static final int MAX_TOOLS = 24;
  static final int MAX_TRIED = 5;

  private static final String SYSTEM = """
      You build pages for one person in Jizza, their personal assistant. A page is made only of the
      fixed components below and is bound to the person's own connector tools, which are listed
      with what each takes and, for read tools, the fields their answer has. You never write code.

      Rules:
      - A part that shows rows may only use a tool marked "reads": true as its source. Use only
        field names that the tool's fields list or sample shows, and pick a fitting format.
      - A tool that changes something (reads: false) is never a source. Put it on a button: a row
        button when it acts on one row, a form's submit when the person types the details, or a
        header button. Map every required input of the tool to {{ row.x }}, {{ form.x }} or a
        fixed value, and write a clear confirmText that names what will happen.
      - Lay the page out for a person glancing at it: numbers (stat, width 3) on top, then the
        main list or table, then charts and forms beside it. Use 3 to 8 parts. Give every part a
        short plain title.
      - If something they asked for needs a tool they don't have, leave it out and say so in notes.
      - Answer with JSON only, no prose and no code fences:
        {"pageTitle": "...", "moduleName": "...", "definition": {...}, "notes": ["..."]}
        notes are short plain sentences for the person: what the page shows, every button that
        changes something outside Jizza, and anything you left out.

      """ + PageCatalogue.TEXT;

  public record ToolPick(UUID serverId, String tool) {}

  public record Request(UUID agentId, UUID moduleId, String slug, String prompt, List<ToolPick> tools) {}

  /** A part of the new page and the tools it reads from or sends to. */
  public record Wire(String componentId, String title, String kind, String role, String serverName, String tool,
                     List<String> fields) {}

  public record Result(UUID moduleId, String slug, String title, String link, boolean changed,
                       List<String> notes, List<Wire> wires, String notReadyToKeep) {}

  private final ModuleUseCase modules;
  private final ModuleDataUseCase data;
  private final LlmClient llm;
  private final CostAccountant costs;

  public PageGenerator(ModuleUseCase modules, ModuleDataUseCase data, LlmClient llm, CostAccountant costs) {
    this.modules = modules;
    this.data = data;
    this.llm = llm;
    this.costs = costs;
  }

  public Result generate(UUID userId, Request in) {
    String prompt = in.prompt() == null ? "" : in.prompt().strip();
    if (prompt.length() < 4) throw new ValidationException("Say what the page should show");
    if (prompt.length() > 2000) throw new ValidationException("Keep the description under 2,000 characters");
    if (!costs.withinBudget(userId)) throw new ValidationException("Your spending limit for this period has been reached");

    boolean changing = in.moduleId() != null && in.slug() != null && !in.slug().isBlank();
    ModuleUseCase.PageView current = changing ? modules.page(userId, in.moduleId(), in.slug()) : null;
    if (current != null && !current.canEdit()) throw new ValidationException("Only the page's owner can change it");
    if (!changing && in.agentId() != null) modules.ownAgent(userId, in.agentId());

    ModuleDataUseCase.Sources sources = data.sources(userId);
    Map<String, Known> known = known(sources);
    List<Known> chosen = chosen(in, current, known);
    List<String> notes = new ArrayList<>();
    if (chosen.isEmpty() && sources.recordTypes().isEmpty()) {
      throw new ValidationException("Add a connector first (Settings > Connectors), or pick the tools the page should use");
    }

    StringBuilder ask = new StringBuilder();
    ask.append("What the person wants:\n").append(prompt).append("\n\nTheir tools:\n");
    ask.append(Json.write(describe(userId, chosen, notes)));
    if (!sources.recordTypes().isEmpty()) {
      ask.append("\n\nLists Jizza keeps for them (source kind records): ");
      ask.append(Json.write(Json.mapper().valueToTree(sources.recordTypes())));
    }
    if (current != null) {
      ask.append("\n\nChange this page. Keep every part, id and setting they did not ask to change. The page now:\n");
      ask.append(Json.write(current.draft()));
    }

    List<Msg> messages = new ArrayList<>(List.of(Msg.system(SYSTEM), Msg.user(ask.toString())));
    JsonNode answer = null;
    JsonNode def = null;
    String problem = null;
    for (int attempt = 0; attempt < 2 && def == null; attempt++) {
      LlmResponse r = llm.complete(ModelTier.STANDARD, messages, List.of());
      costs.record(userId, r.model(), r.inputTokens(), r.outputTokens(), "module-page-build");
      String text = r.text() == null ? "" : r.text();
      try {
        answer = parse(text);
        ObjectNode raw = answer.path("definition").isObject() ? (ObjectNode) answer.path("definition").deepCopy() : Json.obj();
        List<String> fixes = new ArrayList<>();
        bind(raw, known, fixes);
        def = PageDefinitions.check(raw, false);
        notes.addAll(fixes);
      } catch (JizzaException | IllegalArgumentException e) {
        problem = e.getMessage();
        messages.add(Msg.assistant(text));
        messages.add(Msg.user("That page can't be saved: " + problem + ". Answer again with the whole corrected JSON only."));
      }
    }
    if (def == null) throw new ValidationException("Jizza couldn't put that page together (" + problem + "). Try saying it another way.");
    if (def.path("components").isEmpty()) throw new ValidationException("Jizza found nothing to put on that page. Pick the tools it should use.");

    answer.path("notes").forEach(n -> { if (n.isTextual() && !n.asText().isBlank()) notes.add(clip(n.asText(), 300)); });
    String title = clip(answer.path("pageTitle").asText(current != null ? current.title() : "New page"), 80);

    ModuleUseCase.PageView page;
    if (current != null) {
      page = modules.savePage(userId, in.moduleId(), in.slug(), new ModuleUseCase.SavePage(current.title(), null, def));
    } else if (in.moduleId() != null) {
      page = modules.addPage(userId, in.moduleId(), new ModuleUseCase.SavePage(title, null, def));
    } else {
      if (in.agentId() == null) throw new ValidationException("Pick the agent that owns the page");
      ModuleUseCase.ModuleView m = modules.create(userId, new ModuleUseCase.CreateModule(in.agentId(),
          clip(answer.path("moduleName").asText(title), 60), null, null, title, def), "jizza");
      page = modules.page(userId, m.id(), m.pages().get(0).slug());
    }
    String notReady = null;
    try {
      PageDefinitions.check(def, true);
    } catch (JizzaException e) {
      notReady = e.getMessage();
    }
    return new Result(page.moduleId(), page.slug(), page.title(), "/pages/" + page.moduleId() + "/" + page.slug(),
        current != null, notes, wires(def, known), notReady);
  }

  // ── The tools ───────────────────────────────────────────────────────────────

  /** One connector tool the person may use. */
  record Known(UUID serverId, String serverName, ModuleDataUseCase.ToolOption tool) {
    String key() {
      return serverId + "/" + tool.name();
    }
  }

  private static Map<String, Known> known(ModuleDataUseCase.Sources sources) {
    Map<String, Known> out = new LinkedHashMap<>();
    for (ModuleDataUseCase.McpSource s : sources.mcp()) {
      for (ModuleDataUseCase.ToolOption t : s.tools()) {
        Known k = new Known(s.serverId(), s.name(), t);
        out.put(k.key(), k);
      }
    }
    return out;
  }

  private static List<Known> chosen(Request in, ModuleUseCase.PageView current, Map<String, Known> known) {
    Set<String> keys = new java.util.LinkedHashSet<>();
    if (in.tools() != null) {
      for (ToolPick p : in.tools()) {
        if (p == null || p.serverId() == null || p.tool() == null) continue;
        String key = p.serverId() + "/" + p.tool();
        if (!known.containsKey(key)) throw new ValidationException("The tool '" + p.tool() + "' isn't one of your connector tools");
        keys.add(key);
      }
    }
    if (current != null) {
      // Changing a page keeps every tool it already uses within reach.
      for (JsonNode c : current.draft().path("components")) {
        JsonNode src = c.path("source");
        if ("mcp".equals(src.path("kind").asText())) keys.add(src.path("serverId").asText() + "/" + src.path("tool").asText());
        for (JsonNode a : c.path("actions")) {
          JsonNode t = a.path("target");
          if ("mcp".equals(t.path("kind").asText())) keys.add(t.path("serverId").asText() + "/" + t.path("tool").asText());
        }
      }
    }
    if (keys.isEmpty()) keys.addAll(known.keySet());
    return keys.stream().map(known::get).filter(java.util.Objects::nonNull).limit(MAX_TOOLS).toList();
  }

  /** What the model is told about each tool; read tools that need no inputs are tried for their fields. */
  private ArrayNode describe(UUID userId, List<Known> tools, List<String> notes) {
    ArrayNode out = Json.mapper().createArrayNode();
    int tried = 0;
    for (Known k : tools) {
      ModuleDataUseCase.ToolOption t = k.tool();
      ObjectNode o = out.addObject();
      o.put("serverId", k.serverId().toString()).put("connector", k.serverName()).put("tool", t.name())
          .put("label", t.label()).put("reads", t.reads());
      if (t.actionType() != null) o.put("does", t.actionType());
      if (t.description() != null) o.put("description", clip(t.description(), 300));
      ObjectNode inputs = inputs(t.inputSchema());
      o.set("inputs", inputs);
      boolean needsInput = false;
      for (JsonNode v : inputs) if (v.path("required").asBoolean(false)) needsInput = true;
      if (t.reads() && !needsInput && tried < MAX_TRIED) {
        tried++;
        try {
          ObjectNode src = Json.obj().put("kind", "mcp").put("serverId", k.serverId().toString()).put("tool", t.name());
          ModuleDataUseCase.Preview p = data.preview(userId, src);
          o.put("path", p.path());
          ArrayNode fields = o.putArray("fields");
          p.fields().stream().limit(40).forEach(f -> fields.addObject().put("field", f.name()).put("kind", f.kind()).put("format", f.format()));
          ArrayNode sample = o.putArray("sample");
          p.rows().stream().limit(2).forEach(r -> sample.add(clipRow(r)));
          o.put("rows", p.rows().size());
        } catch (JizzaException | IllegalStateException e) {
          o.put("couldNotTry", clip(String.valueOf(e.getMessage()), 200));
          notes.add("Jizza couldn't run " + t.label() + " (" + k.serverName() + ") to see its fields, so check that part: "
              + clip(String.valueOf(e.getMessage()), 160));
        }
      }
    }
    return out;
  }

  /** A tool's inputs, small: name to {type, required, description, enum}. */
  static ObjectNode inputs(JsonNode schema) {
    ObjectNode out = Json.obj();
    if (schema == null || !schema.path("properties").isObject()) return out;
    Set<String> required = new HashSet<>();
    schema.path("required").forEach(r -> required.add(r.asText()));
    schema.path("properties").properties().forEach(e -> {
      if (out.size() >= 25) return;
      JsonNode p = e.getValue();
      ObjectNode i = out.putObject(e.getKey());
      i.put("type", p.path("type").asText("string"));
      if (required.contains(e.getKey())) i.put("required", true);
      if (p.hasNonNull("description")) i.put("description", clip(p.path("description").asText(), 120));
      if (p.path("enum").isArray()) i.set("enum", p.path("enum"));
    });
    return out;
  }

  private static ObjectNode clipRow(ObjectNode row) {
    ObjectNode o = Json.obj();
    row.properties().forEach(e -> {
      if (o.size() >= 30) return;
      JsonNode v = e.getValue();
      if (v.isTextual()) o.put(e.getKey(), clip(v.asText(), 80));
      else if (v.isValueNode()) o.set(e.getKey(), v);
    });
    return o;
  }

  // ── Checking the model's page against the person's tools ────────────────────

  /**
   * Every tool the page names must be one of the person's: a source must be a tool that only reads,
   * and a button that sends to a tool that changes anything always asks first.
   */
  static void bind(ObjectNode def, Map<String, Known> known, List<String> fixes) {
    for (JsonNode node : def.path("components")) {
      if (!node.isObject()) continue;
      ObjectNode c = (ObjectNode) node;
      String title = c.path("title").asText(c.path("id").asText("a part"));
      JsonNode src = c.path("source");
      if ("mcp".equals(src.path("kind").asText())) {
        Known k = known.get(src.path("serverId").asText() + "/" + src.path("tool").asText());
        if (k == null) {
          c.putObject("source").put("kind", "none");
          fixes.add("'" + title + "' asked for a tool you don't have, so it has no data yet.");
        } else if (!k.tool().reads()) {
          c.putObject("source").put("kind", "none");
          fixes.add("'" + title + "' would have shown " + k.tool().label() + ", which changes things, so it has no data yet. "
              + "Only tools marked Read can fill a part.");
        }
      } else if ("api".equals(src.path("kind").asText())) {
        c.putObject("source").put("kind", "none");
      }
      for (JsonNode an : c.path("actions")) {
        if (!an.isObject()) continue;
        ObjectNode a = (ObjectNode) an;
        JsonNode t = a.path("target");
        if (!"mcp".equals(t.path("kind").asText())) continue;
        Known k = known.get(t.path("serverId").asText() + "/" + t.path("tool").asText());
        if (k == null) {
          a.putObject("target").put("kind", "none");
          fixes.add("The button '" + a.path("label").asText("Run") + "' asked for a tool you don't have, so it does nothing yet.");
        } else if (!k.tool().reads()) {
          a.put("confirm", true);
        }
      }
    }
  }

  /** Which part reads from or sends to which tool, for the map shown with the result. */
  static List<Wire> wires(JsonNode def, Map<String, Known> known) {
    List<Wire> out = new ArrayList<>();
    for (JsonNode c : def.path("components")) {
      String id = c.path("id").asText();
      String title = c.path("title").asText(id);
      String kind = c.path("kind").asText();
      JsonNode src = c.path("source");
      if ("mcp".equals(src.path("kind").asText())) {
        Known k = known.get(src.path("serverId").asText() + "/" + src.path("tool").asText());
        if (k != null) out.add(new Wire(id, title, kind, "reads", k.serverName(), k.tool().label(),
            List.copyOf(PageDefinitions.usedFields(c))));
      }
      for (JsonNode a : c.path("actions")) {
        JsonNode t = a.path("target");
        if (!"mcp".equals(t.path("kind").asText())) continue;
        Known k = known.get(t.path("serverId").asText() + "/" + t.path("tool").asText());
        if (k == null) continue;
        List<String> sent = new ArrayList<>();
        a.path("inputs").fieldNames().forEachRemaining(sent::add);
        out.add(new Wire(id, title + " · " + a.path("label").asText("Run"), kind, "sends", k.serverName(), k.tool().label(), sent));
      }
    }
    return out;
  }

  static JsonNode parse(String text) {
    String t = text == null ? "" : text.strip();
    int start = t.indexOf('{');
    int end = t.lastIndexOf('}');
    if (start < 0 || end <= start) throw new ValidationException("the answer had no page in it");
    try {
      JsonNode n = Json.mapper().readTree(t.substring(start, end + 1));
      if (!n.isObject()) throw new ValidationException("the answer had no page in it");
      if (!n.path("definition").isObject() && n.path("components").isArray()) {
        ObjectNode wrapped = Json.obj();
        wrapped.set("definition", n);
        return wrapped;
      }
      return n;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new ValidationException("the page wasn't valid JSON");
    }
  }

  static String clip(String s, int max) {
    if (s == null) return "";
    String t = s.strip();
    return t.length() <= max ? t : t.substring(0, max - 1) + "…";
  }
}
