package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A saved browser recording as a file to share ({@code "format": "jizza-recording"}): its steps
 * as {@link RecordingGraph#open} reads them back, loops included, and the inputs it asks for.
 *
 * <p>Nothing personal goes in it. Every value a run is given (an input's default, the value
 * recorded beside it, a value read earlier) is left empty, and a choice the loop makes per item
 * too. A saved login keeps only its name and which of its fields was typed; a password is never
 * there to begin with. Previews, uploaded file names, the query and fragment of the pages' web
 * addresses, the names a list showed, the builder's own settings and every node id are left out.
 * What stays is what the steps do: their actions, elements, labels, notes, the text typed into
 * fields that are not inputs, named values, list patterns and outcomes.
 *
 * <p>Pure on purpose: the same recording always exports the same way.
 */
final class RecordingExport {

  static final String FORMAT = "jizza-recording";
  static final int VERSION = 1;
  private static final Set<String> VALUE_FIELDS = Set.of("text", "value", "password", "secret",
      "promptText");
  /** Meta that belongs to this account, this run or this page visit, never to the steps. */
  private static final List<String> PRIVATE_META = List.of("eachId", "childId", "branchId",
      "preview", "pagePreview", "typedText", "config", "fileName", "fileNames", "files", "imported",
      "loginName");

  /** The item, and the card it is in, a list choice's name ends with: {@code "06:30 PM" in "Rakki"}. */
  private static final java.util.regex.Pattern LABEL_CHOICE =
      java.util.regex.Pattern.compile("\\s*\"[^\"]+\"(?: in \"[^\"]+\")?\\s*$");

  private RecordingExport() {}

  /**
   * @param loginName the name of a saved login by its id, or null when it is not known
   */
  static ObjectNode toFile(String name, String description, RecordingGraph.Opened opened,
                           Function<String, String> loginName, Instant exportedAt) {
    ObjectNode file = Json.obj().put("format", FORMAT).put("version", VERSION).put("name", name);
    if (description != null && !description.isBlank()) file.put("description", description);
    file.put("startUrl", opened.startUrl());
    ArrayNode steps = file.putArray("steps");
    List<String> left = new ArrayList<>();
    String loopItemCss = null;
    int seq = 0;
    for (ObjectNode step : opened.steps()) {
      String action = step.path("action").asText();
      if (StepCompiler.KEEP.equals(action)) {
        // A builder step (a Notify, a Run a workflow) names things in this account only.
        left.add(step.path("label").asText(step.path("meta").path("kind").asText("Step")));
        continue;
      }
      if (StepCompiler.EACH.equals(action)) {
        loopItemCss = step.path("input").path("list").path("itemCss").asText(null);
      } else if (StepCompiler.END_EACH.equals(action)) {
        loopItemCss = null;
      }
      steps.add(step(step, seq++, loopItemCss, loginName));
    }
    if (!left.isEmpty()) {
      ArrayNode not = file.putArray("notExported");
      left.forEach(not::add);
    }
    ArrayNode inputs = file.putArray("inputs");
    for (JsonNode field : opened.inputs()) {
      if (!(field instanceof ObjectNode f)) continue;
      ObjectNode copy = f.deepCopy();
      copy.remove("default");
      inputs.add(copy);
    }
    file.put("exportedAt", exportedAt.toString());
    return file;
  }

  /** {@code Book a train ticket.jizza.json}: the name, without what a file name can't hold. */
  static String fileName(String name) {
    String clean = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ")
        .replaceAll("\\s+", " ").strip();
    if (clean.startsWith(".")) clean = clean.replaceFirst("^\\.+", "").strip();
    if (clean.isEmpty()) clean = "recording";
    if (clean.length() > 100) clean = clean.substring(0, 100).strip();
    return clean + ".jizza.json";
  }

  private static ObjectNode step(ObjectNode original, int seq, String loopItemCss,
                                 Function<String, String> loginName) {
    ObjectNode step = original.deepCopy();
    step.remove("nodeId");
    step.put("seq", seq);
    String action = step.path("action").asText();
    ObjectNode input = step.path("input") instanceof ObjectNode in ? in : step.putObject("input");
    input.remove("session");
    ObjectNode meta = step.path("meta") instanceof ObjectNode m ? m : step.putObject("meta");
    boolean sensitive = meta.path("sensitive").asBoolean(false);

    // A saved login: only its name, and whether its username or password was typed.
    String ref = step.path("secretRef").asText("");
    step.remove("secretRef");
    input.remove("secretRef");
    if (!ref.isBlank()) {
      ObjectNode secret = step.putObject("secretRef");
      String named = loginName == null ? null : loginName.apply(ref);
      if (named != null && !named.isBlank()) secret.put("loginName", named.strip());
      secret.put("field", sensitive ? "password" : "username");
    }
    if (sensitive || !ref.isBlank()) VALUE_FIELDS.forEach(input::remove);

    // Each value a run is given: no default, and nothing recorded in its place.
    if (step.path("mappings") instanceof ObjectNode mappings) {
      for (Iterator<Map.Entry<String, JsonNode>> it = mappings.fields(); it.hasNext(); ) {
        Map.Entry<String, JsonNode> mapping = it.next();
        if (mapping.getValue() instanceof ObjectNode m) m.remove("default");
        blank(input, mapping.getKey());
      }
    }
    // Inside a loop, choosing from the loop's own list chooses each item: not the one recorded.
    if (loopItemCss != null && "browser.clickItem".equals(action)
        && loopItemCss.equals(input.path("itemCss").asText(null))) {
      input.put("item", "");
    }
    // A list choice whose item a run is given no longer names the one recorded in its name.
    if ("browser.clickItem".equals(action) && input.path("item").asText("x").isEmpty()) {
      String label = step.path("label").asText("");
      String plain = LABEL_CHOICE.matcher(label).replaceFirst("").strip();
      if (!plain.isEmpty()) step.put("label", plain);
    }
    // The file a recording uploaded was the person's own.
    if ("browser.uploadFile".equals(action)) input.remove("file");

    PRIVATE_META.forEach(meta::remove);
    if (meta.path("url").isTextual()) {
      String url = withoutQuery(meta.get("url").asText());
      if (url == null) meta.remove("url");
      else meta.put("url", url);
    }
    if (meta.path("list") instanceof ObjectNode list) {
      // The names a list showed while recording are the page's data, not the step's.
      list.remove(List.of("options", "groups"));
    }
    return step;
  }

  /** Empties a value of the step's inputs by its dotted path: a list becomes an empty list. */
  private static void blank(ObjectNode input, String path) {
    JsonNode now = StepCompiler.valueAt(input, path);
    if (now == null) return;
    StepCompiler.setAt(input, path, now.isArray() ? Json.mapper().createArrayNode()
        : Json.mapper().getNodeFactory().textNode(""));
  }

  /** A page's address without its query or fragment; null when it is not one. */
  static String withoutQuery(String url) {
    if (url == null || url.isBlank()) return null;
    try {
      URI uri = URI.create(url.strip());
      if (uri.getScheme() == null || uri.getRawAuthority() == null) return null;
      // No user name or password before the host either.
      String host = uri.getHost() == null ? null : uri.getHost();
      if (host == null) return null;
      return new URI(uri.getScheme(), null, host, uri.getPort(), uri.getRawPath() == null ? null
          : uri.getPath(), null, null).toString();
    } catch (IllegalArgumentException | java.net.URISyntaxException e) {
      return null;
    }
  }
}
