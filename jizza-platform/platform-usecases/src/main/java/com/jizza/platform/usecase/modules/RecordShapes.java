package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Turns what a tool gives back into rows, and guesses what each field is (the first draft of a
 * record type, which the person or Jizza then confirms). Deterministic: no model is asked.
 */
public final class RecordShapes {

  private RecordShapes() {}

  public static final int MAX_ROWS = 500;

  /** A field as guessed: its name (dotted for nested), kind, a label, and a format to show it in. */
  public record FieldGuess(String name, String label, String kind, String format, List<String> tags) {}

  /** A list found inside an output, and how many rows it holds. */
  public record ListPath(String path, int count) {}

  private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}([T ][0-9:.]+(Z|[+-]\\d{2}:?\\d{2})?)?$");
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

  /** Every list of objects in an output, up to three levels deep, largest first. */
  public static List<ListPath> listPaths(JsonNode output) {
    List<ListPath> out = new ArrayList<>();
    walk(output, "", 0, out);
    out.sort((a, b) -> Integer.compare(b.count(), a.count()));
    return out;
  }

  private static void walk(JsonNode n, String path, int depth, List<ListPath> out) {
    if (n == null || depth > 3) return;
    if (n.isArray()) {
      if (!n.isEmpty() && n.get(0).isObject()) out.add(new ListPath(path, n.size()));
      return;
    }
    if (n.isObject()) n.properties().forEach(e -> walk(e.getValue(), path.isEmpty() ? e.getKey() : path + "." + e.getKey(), depth + 1, out));
  }

  /**
   * The rows at {@code path} (dotted). With no path: the output itself when it is a list, else the
   * largest list inside it, else the output as one row.
   */
  public static List<ObjectNode> rows(JsonNode output, String path) {
    JsonNode at = output;
    if (path != null && !path.isBlank()) {
      for (String part : path.split("\\.")) at = at == null ? null : at.get(part);
    } else if (output != null && !output.isArray()) {
      List<ListPath> lists = listPaths(output);
      if (!lists.isEmpty()) return rows(output, lists.get(0).path());
    }
    List<ObjectNode> out = new ArrayList<>();
    if (at == null || at.isNull() || at.isMissingNode()) return out;
    if (at.isArray()) {
      for (JsonNode r : at) {
        if (out.size() >= MAX_ROWS) break;
        if (r.isObject()) out.add(flatten((ObjectNode) r));
        else if (r.isValueNode()) out.add(Json.obj().set("value", r));
      }
    } else if (at.isObject()) {
      out.add(flatten((ObjectNode) at));
    } else {
      out.add(Json.obj().set("value", at));
    }
    return out;
  }

  /** Nested objects become dotted names one and two levels down; lists stay as they are. */
  public static ObjectNode flatten(ObjectNode row) {
    ObjectNode out = Json.obj();
    flattenInto(row, "", out, 0);
    return out;
  }

  private static void flattenInto(ObjectNode n, String prefix, ObjectNode out, int depth) {
    n.properties().forEach(e -> {
      String name = prefix + e.getKey();
      JsonNode v = e.getValue();
      if (v.isObject() && depth < 2) flattenInto((ObjectNode) v, name + ".", out, depth + 1);
      else out.set(name, v);
    });
  }

  /** Keeps only the named fields of each row. */
  public static List<ObjectNode> project(List<ObjectNode> rows, java.util.Collection<String> fields) {
    if (fields == null || fields.isEmpty()) return rows;
    List<ObjectNode> out = new ArrayList<>(rows.size());
    for (ObjectNode r : rows) {
      ObjectNode p = Json.obj();
      for (String f : fields) if (r.has(f)) p.set(f, r.get(f));
      out.add(p);
    }
    return out;
  }

  /** Guesses each field's kind from the first rows. */
  public static List<FieldGuess> guess(List<ObjectNode> rows) {
    Map<String, String> kinds = new LinkedHashMap<>();
    int seen = 0;
    for (ObjectNode r : rows) {
      if (seen++ > 50) break;
      r.properties().forEach(e -> kinds.merge(e.getKey(), kindOf(e.getKey(), e.getValue()), RecordShapes::wider));
    }
    List<FieldGuess> out = new ArrayList<>();
    kinds.forEach((name, kind) -> out.add(new FieldGuess(name, label(name), kind, format(name, kind), tags(name, kind))));
    return out;
  }

  static String kindOf(String name, JsonNode v) {
    if (v == null || v.isNull()) return "empty";
    if (v.isBoolean()) return "boolean";
    if (v.isNumber()) return moneyish(name) ? "money" : percentish(name) ? "percent" : "number";
    if (v.isArray()) return "list";
    if (v.isObject()) return "object";
    String s = v.asText();
    if (ISO_DATE.matcher(s).matches()) return s.length() > 10 ? "datetime" : "date";
    if (EMAIL.matcher(s).matches()) return "email";
    if (s.startsWith("http://") || s.startsWith("https://")) return "url";
    if (s.length() > 140) return "longtext";
    return "text";
  }

  private static String wider(String a, String b) {
    if (a.equals(b) || "empty".equals(b)) return a;
    if ("empty".equals(a)) return b;
    if (List.of("number", "money", "percent").contains(a) && List.of("number", "money", "percent").contains(b)) return a;
    if ("date".equals(a) && "datetime".equals(b) || "datetime".equals(a) && "date".equals(b)) return "datetime";
    return "text";
  }

  static boolean moneyish(String name) {
    String n = name.toLowerCase(Locale.ROOT);
    return n.contains("price") || n.contains("amount") || n.contains("value") || n.contains("pnl")
        || n.contains("cost") || n.contains("balance") || n.contains("salary") || n.contains("total")
        || n.contains("revenue") || n.contains("fee");
  }

  static boolean percentish(String name) {
    String n = name.toLowerCase(Locale.ROOT);
    return n.contains("percent") || n.endsWith("pct") || n.contains("_pct") || n.contains("ratio") || n.contains("change");
  }

  private static String format(String name, String kind) {
    return switch (kind) {
      case "money" -> "money";
      case "percent" -> "percent";
      case "number" -> "number";
      case "date" -> "date";
      case "datetime" -> "datetime";
      case "boolean" -> "boolean";
      case "url" -> "url";
      case "email" -> "email";
      default -> name.toLowerCase(Locale.ROOT).contains("status") || name.toLowerCase(Locale.ROOT).contains("stage") ? "badge" : "text";
    };
  }

  private static List<String> tags(String name, String kind) {
    String n = name.toLowerCase(Locale.ROOT);
    List<String> t = new ArrayList<>();
    if (n.contains("symbol") || n.contains("ticker")) t.add("instrument.symbol");
    if ("money".equals(kind)) t.add("amount.value");
    if ("email".equals(kind)) t.add("person.email");
    if (n.endsWith("name") && (n.contains("first") || n.contains("last") || n.contains("full") || n.equals("name"))) t.add("person.name");
    if (n.contains("due")) t.add("date.due");
    if (n.contains("status") || n.contains("stage")) t.add("status");
    return t;
  }

  /** "average_price" → "Average price", "user.firstName" → "User first name". */
  public static String label(String name) {
    String s = name.replace('.', ' ').replace('_', ' ').replace('-', ' ')
        .replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT).trim();
    if (s.isEmpty()) return name;
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  /** The guesses as JSON, the shape a record type's {@code fields} keeps. */
  public static ArrayNode asJson(List<FieldGuess> guesses) {
    ArrayNode a = Json.mapper().createArrayNode();
    for (FieldGuess g : guesses) {
      ObjectNode o = a.addObject();
      o.put("name", g.name()).put("label", g.label()).put("kind", g.kind()).put("format", g.format());
      ArrayNode tags = o.putArray("tags");
      g.tags().forEach(tags::add);
    }
    return a;
  }
}
