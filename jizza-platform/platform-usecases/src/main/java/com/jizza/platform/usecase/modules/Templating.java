package com.jizza.platform.usecase.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills {@code {{ row.symbol }}} style placeholders in a page's inputs. Only dotted lookups, never
 * expressions, so a page can't run code. A value that is a single placeholder keeps its type.
 */
public final class Templating {

  private Templating() {}

  private static final Pattern ONE = Pattern.compile("^\\s*\\{\\{\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*}}\\s*$");
  private static final Pattern ANY = Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*}}");

  public static JsonNode render(String template, Map<String, JsonNode> scope) {
    if (template == null) return Json.mapper().getNodeFactory().nullNode();
    Matcher one = ONE.matcher(template);
    if (one.matches()) {
      JsonNode v = lookup(one.group(1), scope);
      return v == null ? Json.mapper().getNodeFactory().nullNode() : v;
    }
    Matcher m = ANY.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      JsonNode v = lookup(m.group(1), scope);
      m.appendReplacement(sb, Matcher.quoteReplacement(v == null || v.isNull() ? "" : v.isValueNode() ? v.asText() : Json.write(v)));
    }
    m.appendTail(sb);
    return Json.mapper().getNodeFactory().textNode(sb.toString());
  }

  public static ObjectNode renderAll(JsonNode inputs, Map<String, JsonNode> scope) {
    ObjectNode out = Json.obj();
    if (inputs == null) return out;
    inputs.properties().forEach(e -> {
      JsonNode v = render(e.getValue().asText(""), scope);
      if (!(v.isNull() || v.isTextual() && v.asText().isEmpty())) out.set(e.getKey(), v);
    });
    return out;
  }

  /**
   * {@code row.a.b}: the scope's {@code row}, then {@code a.b} as a flat dotted name or a path. A
   * bare name such as {@code {{ symbol }}} is the row's field, else the form's answer.
   */
  static JsonNode lookup(String path, Map<String, JsonNode> scope) {
    int dot = path.indexOf('.');
    String head = dot < 0 ? path : path.substring(0, dot);
    if (!scope.containsKey(head)) {
      for (String s : new String[] {"row", "form"}) {
        JsonNode v = lookup(s + "." + path, scope);
        if (v != null && !v.isNull() && !v.isMissingNode()) return v;
      }
      return null;
    }
    JsonNode at = scope.get(head);
    if (at == null || dot < 0) return at;
    String rest = path.substring(dot + 1);
    if (at.has(rest)) return at.get(rest);
    for (String part : rest.split("\\.")) {
      if (at == null) return null;
      at = at.get(part);
    }
    return at;
  }
}
