package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The shape of a page definition and its checks. A page is a list of components from a fixed
 * catalogue, each with a variant from that component's own list, a data source, the fields it
 * shows and the actions it offers. Anything else is refused, so no page can carry code, HTML or
 * CSS: the web app draws every component itself.
 */
public final class PageDefinitions {

  private PageDefinitions() {}

  public static final int MAX_COMPONENTS = 60;
  public static final int MAX_BYTES = 256 * 1024;

  /** Every component kind and its design variants; the first variant is the default. */
  public static final Map<String, List<String>> VARIANTS = Map.ofEntries(
      Map.entry("list", List.of("plain", "avatar", "badge", "two-line", "timeline")),
      Map.entry("table", List.of("compact", "comfortable", "striped", "borderless")),
      Map.entry("cards", List.of("tile", "media", "stat", "compact")),
      Map.entry("kanban", List.of("plain", "counts")),
      Map.entry("calendar", List.of("agenda", "month")),
      Map.entry("tree", List.of("indented", "outline")),
      Map.entry("detail", List.of("two-column", "sections", "single")),
      Map.entry("form", List.of("single", "steps", "inline")),
      Map.entry("keyvalue", List.of("plain", "boxed")),
      Map.entry("stat", List.of("number", "ring", "meter")),
      Map.entry("chart", List.of("line", "area", "bar", "hbar", "donut")),
      Map.entry("button", List.of("primary", "secondary", "danger")),
      Map.entry("alert", List.of("info", "warning", "danger", "success")),
      Map.entry("text", List.of("plain", "callout")),
      Map.entry("section", List.of("plain", "card")),
      Map.entry("filterbar", List.of("chips", "dropdowns")));

  /** Component kinds that show rows from a data source. */
  public static final Set<String> DATA_KINDS = Set.of("list", "table", "cards", "kanban", "calendar", "tree",
      "detail", "keyvalue", "stat", "chart", "alert");

  public static final Set<String> SOURCE_KINDS = Set.of("none", "mcp", "api", "records", "sample");
  public static final Set<String> TARGET_KINDS = Set.of("mcp", "api", "workflow", "record", "none");
  public static final Set<String> ACTION_PLACES = Set.of("row", "header", "submit", "bulk", "button");
  public static final Set<String> FORMATS = Set.of("text", "number", "money", "percent", "date", "datetime",
      "relative", "boolean", "url", "email", "badge", "image");

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,40}");
  private static final Pattern TEMPLATE_REF = Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*}}");

  /** An empty page. */
  public static ObjectNode empty() {
    ObjectNode def = Json.obj();
    def.putArray("components");
    def.putArray("filters");
    return def;
  }

  /**
   * Checks a definition and returns a clean copy. {@code strict} is for publishing: then every data
   * component must have a source and every action a target with its required inputs.
   */
  public static ObjectNode check(JsonNode def, boolean strict) {
    if (def == null || def.isNull() || def.isMissingNode()) return empty();
    if (!def.isObject()) throw new ValidationException("A page definition must be an object");
    if (Json.write(def).length() > MAX_BYTES) throw new ValidationException("This page is too large (256 KB at most)");
    ObjectNode out = Json.obj();
    JsonNode comps = def.path("components");
    if (!comps.isMissingNode() && !comps.isArray()) throw new ValidationException("'components' must be a list");
    if (comps.size() > MAX_COMPONENTS) throw new ValidationException("A page holds " + MAX_COMPONENTS + " components at most");
    ArrayNode list = out.putArray("components");
    Set<String> ids = new HashSet<>();
    for (JsonNode c : comps) list.add(component(c, ids, strict));
    ArrayNode filters = out.putArray("filters");
    for (JsonNode f : def.path("filters")) {
      if (!f.isObject() || f.path("field").asText("").isBlank()) continue;
      ObjectNode clean = filters.addObject();
      clean.put("field", f.path("field").asText());
      clean.put("label", text(f, "label", 60, f.path("field").asText()));
    }
    if (def.has("notes")) out.put("notes", text(def, "notes", 500, ""));
    return out;
  }

  private static ObjectNode component(JsonNode c, Set<String> ids, boolean strict) {
    if (!c.isObject()) throw new ValidationException("Every component must be an object");
    String id = c.path("id").asText("");
    if (!ID.matcher(id).matches()) throw new ValidationException("Component id '" + id + "' must be 1-40 letters, digits, - or _");
    if (!ids.add(id)) throw new ValidationException("Two components share the id '" + id + "'");
    String kind = c.path("kind").asText("");
    List<String> variants = VARIANTS.get(kind);
    if (variants == null) throw new ValidationException("'" + kind + "' is not a component Jizza knows");
    String variant = c.path("variant").asText(variants.get(0));
    if (!variants.contains(variant)) {
      throw new ValidationException("A " + kind + " has no design '" + variant + "'. Pick one of " + String.join(", ", variants));
    }
    ObjectNode o = Json.obj();
    o.put("id", id);
    o.put("kind", kind);
    o.put("variant", variant);
    o.put("title", text(c, "title", 80, ""));
    int width = c.path("width").asInt(12);
    o.put("width", Math.max(1, Math.min(12, width)));
    if (c.has("description")) o.put("description", text(c, "description", 300, ""));

    JsonNode source = c.path("source");
    if (source.isObject()) o.set("source", source(source));
    else if (strict && DATA_KINDS.contains(kind)) throw new ValidationException("'" + label(o) + "' has no data to show yet");
    if (strict && DATA_KINDS.contains(kind) && "none".equals(o.path("source").path("kind").asText("none"))) {
      throw new ValidationException("'" + label(o) + "' has no data to show yet");
    }

    ArrayNode fields = o.putArray("fields");
    for (JsonNode f : c.path("fields")) {
      if (!f.isObject() || f.path("field").asText("").isBlank()) continue;
      ObjectNode clean = fields.addObject();
      clean.put("field", text(f, "field", 120, ""));
      clean.put("label", text(f, "label", 60, f.path("field").asText()));
      String format = f.path("format").asText("text");
      clean.put("format", FORMATS.contains(format) ? format : "text");
      if (f.has("slot")) clean.put("slot", text(f, "slot", 30, ""));
      if (f.has("hidden")) clean.put("hidden", f.path("hidden").asBoolean(false));
      if (f.has("currency")) clean.put("currency", text(f, "currency", 3, "INR"));
      if (f.has("color")) clean.put("color", text(f, "color", 20, ""));
    }

    JsonNode helpers = c.path("helpers");
    if (helpers.isObject()) o.set("helpers", plain(helpers, 4));
    JsonNode options = c.path("options");
    if (options.isObject()) o.set("options", plain(options, 6));
    JsonNode visible = c.path("visibleWhen");
    if (visible.isObject()) o.set("visibleWhen", plain(visible, 3));

    ArrayNode actions = o.putArray("actions");
    Set<String> actionIds = new HashSet<>();
    for (JsonNode a : c.path("actions")) actions.add(action(a, actionIds, strict, o));
    return o;
  }

  static ObjectNode source(JsonNode s) {
    String kind = s.path("kind").asText("none");
    if (!SOURCE_KINDS.contains(kind)) throw new ValidationException("'" + kind + "' is not a kind of data source");
    ObjectNode o = Json.obj();
    o.put("kind", kind);
    copyText(s, o, "serverId", "tool", "serviceId", "actionId", "recordTypeId", "path", "recordTypeName");
    if (s.has("args")) {
      if (!s.path("args").isObject()) throw new ValidationException("A source's inputs must be an object");
      o.set("args", plain(s.path("args"), 5));
    }
    if (s.has("refreshSeconds")) o.put("refreshSeconds", Math.max(0, Math.min(86400, s.path("refreshSeconds").asInt(60))));
    if ("sample".equals(kind)) {
      ArrayNode rows = o.putArray("rows");
      int n = 0;
      for (JsonNode r : s.path("rows")) if (r.isObject() && n++ < 200) rows.add(plain(r, 4));
    }
    return o;
  }

  private static ObjectNode action(JsonNode a, Set<String> ids, boolean strict, ObjectNode owner) {
    if (!a.isObject()) throw new ValidationException("Every action must be an object");
    String id = a.path("id").asText("");
    if (!ID.matcher(id).matches()) throw new ValidationException("Action id '" + id + "' must be 1-40 letters, digits, - or _");
    if (!ids.add(id)) throw new ValidationException("Two actions on '" + label(owner) + "' share the id '" + id + "'");
    ObjectNode o = Json.obj();
    o.put("id", id);
    o.put("label", text(a, "label", 40, "Run"));
    String on = a.path("on").asText("button");
    o.put("on", ACTION_PLACES.contains(on) ? on : "button");
    String style = a.path("style").asText("primary");
    o.put("style", List.of("primary", "secondary", "danger").contains(style) ? style : "primary");
    o.put("confirm", a.path("confirm").asBoolean(true));
    if (a.has("successMessage")) o.put("successMessage", text(a, "successMessage", 160, ""));
    if (a.has("confirmText")) o.put("confirmText", text(a, "confirmText", 300, ""));
    JsonNode t = a.path("target");
    ObjectNode target = o.putObject("target");
    String kind = t.path("kind").asText("none");
    if (!TARGET_KINDS.contains(kind)) throw new ValidationException("'" + kind + "' is not something an action can run");
    target.put("kind", kind);
    copyText(t, target, "serverId", "tool", "serviceId", "actionId", "workflowId", "recordTypeId", "op", "pageSlug");
    if ("record".equals(kind)) {
      String op = target.path("op").asText("create");
      if (!List.of("create", "update", "delete").contains(op)) throw new ValidationException("A record action creates, updates or deletes");
      target.put("op", op);
    }
    if (strict && "none".equals(kind)) throw new ValidationException("The action '" + o.path("label").asText() + "' does nothing yet");
    JsonNode inputs = a.path("inputs");
    ObjectNode clean = o.putObject("inputs");
    if (inputs.isObject()) inputs.properties().forEach(e -> {
      if (e.getValue().isValueNode()) clean.put(e.getKey(), e.getValue().asText());
    });
    ArrayNode after = o.putArray("after");
    for (JsonNode x : a.path("after")) {
      String v = x.asText("");
      if (List.of("refresh", "toast", "close", "reset").contains(v)) after.add(v);
    }
    return o;
  }

  /** The row fields an action's inputs read ({@code {{ row.symbol }}} gives {@code symbol}). */
  public static Set<String> rowRefs(JsonNode component) {
    Set<String> out = new LinkedHashSet<>();
    for (JsonNode a : component.path("actions")) {
      List<String> texts = new java.util.ArrayList<>();
      a.path("inputs").properties().forEach(e -> texts.add(e.getValue().asText("")));
      texts.add(a.path("confirmText").asText(""));
      texts.add(a.path("successMessage").asText(""));
      texts.forEach(text -> {
        Matcher m = TEMPLATE_REF.matcher(text);
        while (m.find()) {
          String path = m.group(1);
          if (path.startsWith("row.")) out.add(path.substring(4));
          else if (!path.startsWith("form.") && !path.startsWith("filter.")) out.add(path);
        }
      });
    }
    return out;
  }

  /** Every field a component reads from its rows, so nothing else leaves the server. */
  public static Set<String> usedFields(JsonNode component) {
    Set<String> out = new LinkedHashSet<>();
    component.path("fields").forEach(f -> out.add(f.path("field").asText()));
    JsonNode h = component.path("helpers");
    if (h.hasNonNull("groupBy")) out.add(h.path("groupBy").asText());
    h.path("filters").forEach(f -> out.add(f.asText()));
    if (h.path("sort").hasNonNull("field")) out.add(h.path("sort").path("field").asText());
    JsonNode opt = component.path("options");
    for (String k : List.of("valueField", "labelField", "xField", "yField", "statusField", "dateField", "parentField",
        "idField", "compareField", "titleField", "field", "whenField")) {
      if (opt.hasNonNull(k)) out.add(opt.path(k).asText());
    }
    out.addAll(rowRefs(component));
    out.remove("");
    return out;
  }

  /**
   * The fields one component's rows must carry on a page: its own, the fields anything on the page
   * can narrow by (page filters, filter bars, click-to-filter charts) and the fields of any part that
   * follows the row picked in it.
   */
  public static Set<String> pageFields(JsonNode def, JsonNode component) {
    Set<String> out = new LinkedHashSet<>(usedFields(component));
    String id = component.path("id").asText("");
    def.path("filters").forEach(f -> out.add(f.path("field").asText("")));
    for (JsonNode c : def.path("components")) {
      String kind = c.path("kind").asText("");
      if ("filterbar".equals(kind)) {
        c.path("fields").forEach(f -> out.add(f.path("field").asText("")));
        c.path("options").path("values").fieldNames().forEachRemaining(out::add);
      }
      if ("chart".equals(kind) && c.path("options").path("clickToFilter").asBoolean(true)) {
        out.add(c.path("options").path("xField").asText(""));
      }
      if (!id.isEmpty() && id.equals(c.path("options").path("follow").asText(""))) out.addAll(usedFields(c));
    }
    out.remove("");
    return out;
  }

  public static List<JsonNode> components(JsonNode def) {
    List<JsonNode> out = new ArrayList<>();
    def.path("components").forEach(out::add);
    return out;
  }

  public static JsonNode component(JsonNode def, String id) {
    for (JsonNode c : def.path("components")) if (id.equals(c.path("id").asText())) return c;
    return null;
  }

  private static String label(ObjectNode c) {
    String title = c.path("title").asText("");
    return title.isBlank() ? c.path("kind").asText() : title;
  }

  private static void copyText(JsonNode from, ObjectNode to, String... keys) {
    for (String k : keys) if (from.hasNonNull(k)) to.put(k, text(from, k, 200, ""));
  }

  private static String text(JsonNode n, String key, int max, String fallback) {
    String v = n.path(key).isValueNode() ? n.path(key).asText(fallback) : fallback;
    return v.length() > max ? v.substring(0, max) : v;
  }

  /** Copies plain JSON (no deeper than {@code depth}), dropping anything deeper. */
  static JsonNode plain(JsonNode n, int depth) {
    if (n.isValueNode() || n.isNull()) {
      if (n.isTextual() && n.asText().length() > 2000) return Json.mapper().getNodeFactory().textNode(n.asText().substring(0, 2000));
      return n;
    }
    if (depth <= 0) return Json.mapper().getNodeFactory().nullNode();
    if (n.isArray()) {
      ArrayNode a = Json.mapper().createArrayNode();
      int i = 0;
      for (JsonNode x : n) if (i++ < 500) a.add(plain(x, depth - 1));
      return a;
    }
    ObjectNode o = Json.obj();
    n.properties().forEach(e -> o.set(e.getKey(), plain(e.getValue(), depth - 1)));
    return o;
  }
}
