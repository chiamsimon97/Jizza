package com.jizza.devicesim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small scripted browser for server tests, so web workflows exercise the real device protocol
 * without launching Chrome. Pages contain only the element facts browser actions need.
 */
public final class FakeBrowser {

  private static final SecureRandom RANDOM = new SecureRandom();

  private final SimDevice device;
  private final Map<String, Page> pages = new LinkedHashMap<>();
  private String url = "about:blank";
  private String session;
  private Element failedCandidate;
  private boolean failNextCheck;
  private final List<ObjectNode> scriptedSteps = new ArrayList<>();
  /** The item each {@code browser.clickItem} chose, in order. */
  private final List<String> clickedItems = new ArrayList<>();
  /** How many more times the page grows when scrolled to its end ({@code untilEnd}). */
  private int growsOnScroll;
  /** The action handlers by {@code action@version}, so a batch can run them in turn. */
  private final Map<String, java.util.function.Function<JsonNode, JsonNode>> actions =
      new LinkedHashMap<>();

  public FakeBrowser(SimDevice device) {
    this.device = device;
    registerHandlers();
    ObjectNode limits = device.json().createObjectNode();
    limits.put("family", "chrome").put("version", "131.0.6778.86")
        .put("trustedInput", true).put("sessions", 3);
    limits.putArray("allowedSites").add("*");
    device.capability("browser", limits);
  }

  /** Adds or returns a page in the scripted model. */
  public Page page(String pageUrl) {
    return pages.computeIfAbsent(pageUrl, Page::new);
  }

  /** Makes the next element lookup fail with one suggested locator, which is never acted on. */
  public FakeBrowser failNextLookup(Element candidate) {
    this.failedCandidate = candidate;
    return this;
  }

  /** The page loads more this many times when scrolled to its end, then stops growing. */
  public FakeBrowser growsOnScroll(int times) {
    this.growsOnScroll = Math.max(0, times);
    return this;
  }

  /** The items chosen from lists so far ({@code browser.clickItem}), in order. */
  public List<String> clickedItems() {
    return List.copyOf(clickedItems);
  }

  /** Makes the next {@code browser.assert} fail whatever the page shows. */
  public FakeBrowser failNextCheck() {
    this.failNextCheck = true;
    return this;
  }

  private void registerHandlers() {
    handle("browser.open@2", this::open);
    handle("browser.click@2", in -> elementResult(in, "clicked", true).put("navigated", false).put("url", url));
    handle("browser.hover@1", in -> elementResult(in, "hovered", true));
    handle("browser.setText@1", this::setText);
    handle("browser.getText@1", this::getText);
    handle("browser.setCheckbox@1", this::setCheckbox);
    handle("browser.ensureState@1", this::ensureState);
    handle("browser.setNumber@1", this::setNumber);
    handle("browser.tableRow@1", this::tableRow);
    handle("browser.addTags@1", this::addTags);
    handle("browser.pickDateRange@1", in -> {
      find(in);
      return object().put("from", in.path("from").asText()).put("to", in.path("to").asText());
    });
    handle("browser.setRichText@1", in -> {
      find(in).value = in.path("text").asText();
      return object().put("set", true).putArray("mentions");
    });
    handle("browser.answerGrid@1", in -> {
      find(in);
      ObjectNode out = object().put("changed", 0);
      ObjectNode answered = out.putObject("answered");
      JsonNode answers = in.path("answers");
      if (answers.isObject()) answers.fields().forEachRemaining(e -> answered.put(e.getKey(), e.getValue().asText()));
      else for (String part : answers.asText().split("[;\\n]")) {
        int at = part.lastIndexOf(':');
        if (at > 0) answered.put(part.substring(0, at).trim(), part.substring(at + 1).trim());
      }
      return out.put("changed", answered.size());
    });
    handle("browser.siteFills@1", in -> {
      Element element = find(in);
      String value = element.value.isEmpty() ? in.path("expect").asText("") : element.value;
      return object().put("value", value).put("filled", true);
    });
    handle("browser.signInLink@1", in -> {
      String link = in.path("link").asText("").strip();
      if (!link.startsWith("http")) throw new SimDevice.Failure("bad_input", "No sign-in link was given");
      url = link.contains("?") ? link.substring(0, link.indexOf('?')) : link;
      return object().put("opened", true).put("from", "step").put("url", url);
    });
    handle("browser.signInWindow@1", in -> object().put("how", "closed_itself"));
    handle("browser.pickSlot@1", in -> {
      find(in);
      return object().put("picked", in.path("day").asText() + " " + in.path("time").asText());
    });
    handle("browser.alwaysClose@1", in -> object().put("watching", in.path("clear").asBoolean() ? 0 : 1).put("closedNow", false));
    handle("browser.dragDrop@1", in -> elementResult(in, "dragged", true).put("dropped", true));
    handle("browser.getCheckbox@1", in -> object().put("checked", find(in).checked));
    handle("browser.selectItem@1", this::selectItem);
    handle("browser.extractTable@1", this::extractTable);
    handle("browser.selectRadio@1", this::selectRadio);
    handle("browser.getRadio@1", this::getRadio);
    handle("browser.scroll@1", this::scroll);
    handle("browser.listItems@1", this::listItems);
    handle("browser.clickItem@1", this::clickItem);
    handle("browser.sendKeys@1", in -> object().put("sent", true));
    handle("browser.typeInto@1", in -> {
      Element element = find(in);
      if (in.has("text")) element.value = in.path("text").asText();
      return object().put("typed", true);
    });
    handle("browser.exists@1", this::exists);
    handle("browser.assert@1", this::check);
    handle("browser.handleDialog@1", in -> object().put("armed", !"off".equals(in.path("answer").asText()))
        .put("frames", 1));
    handle("browser.switchTo@1", in -> pageDetails());
    handle("browser.refresh@1", in -> pageDetails());
    handle("browser.getSelectors@1", this::selectors);
    handle("browser.pageInfo@1", in -> pageDetails().put("readyState", "complete")
        .put("lang", "en").put("scrollY", 0));
    handle("browser.forward@1", in -> pageDetails().put("moved", false));
    handle("browser.back@1", in -> pageDetails().put("moved", false));
    handle("browser.close@1", in -> {
      if (!"tab".equals(in.path("what").asText())) session = null;
      return object().put("closed", true);
    });
    handle("browser.wait@1", in -> object().put("waitedMs", in.path("ms").asInt(0)));
    handle("browser.screenshot@1", in -> object().put("file", "fake-screenshot"));
    handle("browser.download@1", in -> object().put("file", "fake-download")
        .put("name", "download.bin").put("size", 0));
    handle("browser.pickElement@1", this::pickElement);
    handle("browser.record@1", this::record);
  }

  private void handle(String action, java.util.function.Function<JsonNode, JsonNode> handler) {
    java.util.function.Function<JsonNode, JsonNode> guarded = input -> {
      boolean opensItself = "browser.open@2".equals(action)
          || "browser.record@1".equals(action)
          || ("browser.pickElement@1".equals(action) && input.hasNonNull("url"));
      if (!opensItself) requireSession(input);
      return handler.apply(input);
    };
    actions.put(action, guarded);
    device.handle(action, guarded);
  }

  /**
   * Declares {@code browser.runSteps@1}, as the extension does from milestone B9. Call it before
   * the device sends its manifest. Steps run in order and stop at the first that fails.
   */
  public FakeBrowser enableRunSteps() {
    device.handle("browser.runSteps@1", in -> {
      ObjectNode out = object();
      ObjectNode outputs = out.putObject("steps");
      String batchSession = in.path("session").asText(null);
      for (JsonNode step : in.path("steps")) {
        String key = step.path("key").asText();
        ObjectNode input = step.path("input").deepCopy();
        if (batchSession != null && !input.has("session")) input.put("session", batchSession);
        if (batchSession == null && session != null && !input.has("session")
            && !"browser.open".equals(step.path("action").asText())) {
          input.put("session", session);
        }
        var handler = actions.get(step.path("action").asText() + "@" + step.path("version").asInt(1));
        try {
          if (handler == null) throw new SimDevice.Failure("failed", "Unknown step");
          JsonNode result = handler.apply(input);
          outputs.set(key, result);
          if (result.path("sessionId").isTextual()) batchSession = result.get("sessionId").asText();
        } catch (SimDevice.Failure failure) {
          out.put("failedAt", key);
          if (failure.output != null && failure.output.has("error")) out.set("error", failure.output.get("error"));
          throw new SimDevice.Failure(failure.code, failure.getMessage(), out);
        }
      }
      return out;
    });
    return this;
  }

  private void requireSession(JsonNode input) {
    String requested = input.path("session").asText(null);
    if (session != null && (requested == null || session.equals(requested))) return;
    ObjectNode output = object();
    output.set("error", object().put("kind", "no_session")
        .put("detail", requested == null ? "There is no live browser session"
            : "The requested browser session is not live"));
    throw new SimDevice.Failure("failed", "There is no live browser session", output);
  }

  private JsonNode open(JsonNode in) {
    url = in.path("url").asText(url);
    page(url);
    if (session == null || "newSession".equals(in.path("in").asText())) session = sessionId();
    return pageDetails().put("sessionId", session).put("tabId", "tab-1");
  }

  private JsonNode setText(JsonNode in) {
    Element element = find(in);
    if (in.has("text")) element.value = in.path("text").asText();
    ObjectNode out = object().put("set", true);
    if (!in.has("secretRef") && !"password".equals(element.role)) out.put("value", element.value);
    return out;
  }

  private JsonNode getText(JsonNode in) {
    Element element = find(in);
    String what = in.path("what").asText("text");
    return object().put("text", "value".equals(what) ? element.value : element.text);
  }

  private JsonNode setCheckbox(JsonNode in) {
    Element element = find(in);
    boolean before = element.checked;
    element.checked = switch (in.path("state").asText()) {
      case "checked" -> true;
      case "unchecked" -> false;
      default -> !element.checked;
    };
    return object().put("checked", element.checked).put("changed", before != element.checked);
  }

  private JsonNode ensureState(JsonNode in) {
    Element element = find(in);
    String want = in.path("want").asText();
    boolean on = "on".equals(want) || "open".equals(want);
    boolean changed = element.checked != on;
    element.checked = on;
    return object().put("on", on).put("changed", changed).put("kind", "pressed");
  }

  private JsonNode setNumber(JsonNode in) {
    Element element = find(in);
    String want = in.path("value").asText();
    boolean changed = !want.equals(element.value);
    element.value = want;
    double value = Double.parseDouble(want.replace(',', '.'));
    return object().put("value", value).put("changed", changed).put("presses", changed ? 1 : 0).put("kind", "stepper");
  }

  /** The row of a table element whose cell (in the column, else any) says the value. */
  private JsonNode tableRow(JsonNode in) {
    Element table = find(in);
    String want = in.path("value").asText();
    String column = in.path("column").asText("");
    for (int index = 0; index < table.rows.size(); index++) {
      Map<String, Object> row = table.rows.get(index);
      boolean match = column.isEmpty()
          ? row.values().stream().anyMatch(cell -> want.equals(String.valueOf(cell)))
          : want.equals(String.valueOf(row.get(column)));
      if (match) {
        ObjectNode out = object().put("index", index).put("pressed", !in.path("press").asText("").isEmpty());
        ObjectNode cells = out.putObject("row");
        row.forEach((name, cell) -> cells.put(name, String.valueOf(cell)));
        return out;
      }
    }
    ObjectNode error = object();
    error.putObject("error").put("kind", "item_not_found").put("detail", "No row says " + want).put("url", url);
    throw new SimDevice.Failure("failed", "No row of the table says \"" + want + "\"", error);
  }

  private JsonNode addTags(JsonNode in) {
    Element element = find(in);
    List<String> items = new ArrayList<>();
    JsonNode given = in.path("items");
    if (given.isArray()) given.forEach(item -> items.add(item.asText().trim()));
    else for (String item : given.asText().split("[,;\\n]")) items.add(item.trim());
    items.removeIf(String::isEmpty);
    List<String> have = new ArrayList<>(List.of(element.value.isEmpty() ? new String[0] : element.value.split(", ")));
    ObjectNode out = object();
    ArrayNode added = out.putArray("added");
    ArrayNode already = out.putArray("already");
    for (String item : items) {
      if (have.stream().anyMatch(tag -> tag.equalsIgnoreCase(item))) {
        already.add(item);
      } else {
        have.add(item);
        added.add(item);
      }
    }
    element.value = String.join(", ", have);
    return out;
  }

  private JsonNode selectItem(JsonNode in) {
    Element element = find(in);
    String value = in.path("items").path(0).asText();
    element.value = value;
    ObjectNode out = object();
    out.putArray("selected").add(object().put("value", value).put("label", value));
    return out;
  }

  private JsonNode extractTable(JsonNode in) {
    Element table = find(in);
    ObjectNode out = object();
    ArrayNode columns = out.putArray("columns");
    if (!table.rows.isEmpty()) table.rows.get(0).keySet().forEach(columns::add);
    ArrayNode rows = out.putArray("rows");
    table.rows.forEach(row -> rows.add(device.json().valueToTree(row)));
    return out.put("rowCount", table.rows.size()).put("pages", 1);
  }

  private JsonNode selectRadio(JsonNode in) {
    Element element = find(in);
    element.checked = true;
    return object().set("selected", object().put("value", element.value).put("label", element.label));
  }

  private JsonNode getRadio(JsonNode in) {
    Element element = find(in);
    return object().put("checked", element.checked);
  }

  private JsonNode exists(JsonNode in) {
    try {
      find(in);
      return object().put("exists", true).put("count", 1).put("visible", true);
    } catch (SimDevice.Failure ignored) {
      return object().put("exists", false).put("count", 0).put("visible", false);
    }
  }

  /**
   * Checks the scripted page as the extension does, without waiting: an element that is not
   * there fails the check (never element_not_found), and a soft check reports passed=false.
   */
  private JsonNode check(JsonNode in) {
    String check = in.path("check").asText();
    String want = in.path("text").asText("");
    Double read = null;
    Element element = "url".equals(check) || "title".equals(check) ? null : locate(in);
    String actual;
    boolean passed;
    switch (check) {
      case "url" -> {
        actual = url;
        passed = compare(actual, want, in);
      }
      case "title" -> {
        actual = page(url).title;
        passed = compare(actual, want, in);
      }
      case "gone" -> {
        actual = element == null ? "" : element.text;
        passed = element == null;
      }
      case "shown" -> {
        actual = element == null ? "" : element.text;
        passed = element != null;
      }
      case "text" -> {
        actual = element == null ? "" : element.text;
        passed = element != null && compare(actual, want, in);
      }
      case "value" -> {
        if (element != null && "password".equals(element.role)) {
          ObjectNode error = object();
          error.putObject("error").put("kind", "bad_input").put("url", url)
              .put("detail", "A password field's value is never read");
          throw new SimDevice.Failure("failed", "A password field's value is never read", error);
        }
        actual = element == null ? "" : element.value;
        passed = element != null && compare(actual, want, in);
      }
      case "checked", "unchecked" -> {
        actual = element == null ? "" : element.checked ? "checked" : "unchecked";
        passed = element != null && element.checked == "checked".equals(check);
      }
      case "number" -> {
        actual = element == null ? "" : element.value.isEmpty() ? element.text : element.value;
        read = firstNumber(actual);
        Double want2 = in.path("number").isNumber() ? Double.valueOf(in.path("number").asDouble())
            : firstNumber(in.path("number").asText(""));
        passed = read != null && want2 != null && compareNumbers(read, want2, in.path("compare").asText(""));
        want = in.path("compare").asText("") + " " + in.path("number").asText();
      }
      default -> throw new SimDevice.Failure("bad_input", "Unknown check " + check);
    }
    if (failNextCheck) {
      failNextCheck = false;
      passed = false;
    }
    String shown = actual.length() > 500 ? actual.substring(0, 500) : actual;
    int waited = passed ? 0 : in.path("timeoutMs").asInt(5000);
    ObjectNode out = object().put("passed", passed).put("actual", shown).put("waitedMs", waited);
    if (read != null) out.put("value", read);
    if (passed || in.path("soft").asBoolean(false)) return out;
    String message = in.path("message").asText("").isBlank()
        ? element == null && !"url".equals(check) && !"title".equals(check) && !"gone".equals(check)
            ? "Expected " + in.path("element").path("label").asText("the element") + " to be shown"
            : "Expected the page to show \"" + want + "\", the page shows \"" + shown + "\""
        : in.path("message").asText();
    out.putObject("error").put("kind", "check_failed").put("detail", message).put("url", url);
    throw new SimDevice.Failure("failed", message, out);
  }

  private static boolean compareNumbers(double read, double want, String compare) {
    return switch (compare) {
      case "lt" -> read < want;
      case "lte" -> read <= want;
      case "eq" -> read == want;
      case "gte" -> read >= want;
      case "gt" -> read > want;
      default -> throw new SimDevice.Failure("bad_input", "Say how to compare the number");
    };
  }

  private static final java.util.regex.Pattern NUMBER =
      java.util.regex.Pattern.compile("([-\u2212]?)\\s*(\\d(?:[\\d,. ]*\\d)?)");

  /**
   * The first number in a text, as the extension reads it: currency and spaces ignored, "," a
   * thousands separator unless the number has no "." and ends in ",d" or ",dd", a leading minus.
   */
  static Double firstNumber(String text) {
    java.util.regex.Matcher m = NUMBER.matcher(text == null ? "" : text);
    if (!m.find()) return null;
    String digits = m.group(2).replace(" ", "");
    if (!digits.contains(".") && digits.matches(".*,\\d{1,2}")) {
      int at = digits.lastIndexOf(',');
      digits = digits.substring(0, at).replace(",", "") + "." + digits.substring(at + 1);
    } else {
      digits = digits.replace(",", "");
    }
    int dot = digits.indexOf('.');
    if (dot >= 0 && digits.indexOf('.', dot + 1) >= 0) digits = digits.substring(0, digits.indexOf('.', dot + 1));
    try {
      double value = Double.parseDouble(digits);
      return m.group(1).isEmpty() ? value : -value;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private JsonNode scroll(JsonNode in) {
    requireSession(in);
    if (!in.path("untilEnd").asBoolean(false) || !"bottom".equals(in.path("to").asText())) {
      return object().put("scrollX", 0).put("scrollY", 100).put("atEnd", false);
    }
    int max = Math.max(1, in.path("maxScrolls").asInt(20));
    int rounds = 0;
    while (rounds < max) {
      rounds++;
      if (growsOnScroll == 0) break;
      growsOnScroll--;
    }
    return object().put("scrollX", 0).put("scrollY", 1000 * rounds).put("atEnd", growsOnScroll == 0)
        .put("rounds", rounds);
  }

  private JsonNode listItems(JsonNode in) {
    Element element = find(in);
    int max = Math.max(1, in.path("max").asInt(50));
    ObjectNode out = object();
    ArrayNode items = out.putArray("items");
    for (int i = 0; i < element.items.size() && i < max; i++) {
      items.addObject().put("index", i).put("label", element.items.get(i))
          .put("text", element.items.get(i));
    }
    return out.put("count", items.size());
  }

  private JsonNode clickItem(JsonNode in) {
    Element element = find(in);
    String wanted = in.path("item").asText("");
    int index = element.items.indexOf(wanted);
    if (index < 0 && "index".equals(in.path("by").asText()) && wanted.matches("\\d+")) {
      index = Integer.parseInt(wanted);
      wanted = index < element.items.size() ? element.items.get(index) : wanted;
    }
    if (index < 0 || index >= element.items.size()) {
      ObjectNode error = object();
      error.putObject("error").put("kind", "element_not_found").put("url", url)
          .put("detail", "No item \"" + wanted + "\" in the list");
      throw new SimDevice.Failure("failed", "No item \"" + wanted + "\" in the list", error);
    }
    clickedItems.add(wanted);
    ObjectNode out = object().put("clicked", true).put("navigated", false).put("url", url);
    out.putObject("item").put("index", index).put("label", wanted).put("text", wanted);
    return out;
  }

  private static boolean compare(String actual, String want, JsonNode in) {
    String have = actual.strip().replaceAll("\\s+", " ");
    String expected = want.strip().replaceAll("\\s+", " ");
    boolean ignoreCase = in.path("ignoreCase").asBoolean(false);
    return switch (in.path("match").asText("contains")) {
      case "equals" -> ignoreCase ? have.equalsIgnoreCase(expected) : have.equals(expected);
      case "matches" -> java.util.regex.Pattern.compile(expected,
          ignoreCase ? java.util.regex.Pattern.CASE_INSENSITIVE : 0).matcher(have).find();
      default -> ignoreCase
          ? have.toLowerCase(java.util.Locale.ROOT).contains(expected.toLowerCase(java.util.Locale.ROOT))
          : have.contains(expected);
    };
  }

  private JsonNode selectors(JsonNode in) {
    Element element = in.has("element") ? find(in) : firstElement();
    ObjectNode bundle = bundle(element);
    ObjectNode out = object();
    out.set("element", bundle);
    return out.put("css", "[aria-label=\"" + element.name + "\"]").put("xpath", "//*");
  }

  /**
   * Scripts one step the person "does" while a recording runs. A sensitive step is sent without
   * its value, as the real extension does.
   */
  public FakeBrowser recordedStep(String action, int version, String label, ObjectNode input,
                                  boolean sensitive) {
    ObjectNode step = object().put("seq", scriptedSteps.size()).put("action", action)
        .put("version", version).put("label", label);
    step.set("input", input);
    ObjectNode meta = step.putObject("meta");
    meta.put("url", url).put("sensitive", sensitive);
    if (sensitive) step.putNull("secretRef");
    scriptedSteps.add(step);
    return this;
  }

  private JsonNode record(JsonNode in) {
    String recordingId = in.path("recordingId").asText();
    for (ObjectNode step : scriptedSteps) {
      ObjectNode data = object().put("recordingId", recordingId);
      data.set("step", step);
      device.event("browser.recording.step", data);
    }
    device.event("browser.recording.stopped", object().put("recordingId", recordingId)
        .put("stepCount", scriptedSteps.size()).put("stoppedBy", "person"));
    return object().put("stepCount", scriptedSteps.size()).put("stoppedBy", "person");
  }

  private JsonNode pickElement(JsonNode in) {
    if (in.hasNonNull("url")) {
      url = in.path("url").asText();
      page(url);
      if (session == null) session = sessionId();
    }
    Element element = firstElement();
    ObjectNode out = object();
    out.set("element", bundle(element));
    return out.put("preview", "fake-preview").put("url", url);
  }

  private ObjectNode elementResult(JsonNode in, String field, boolean value) {
    find(in);
    return object().put(field, value);
  }

  private Element find(JsonNode in) {
    if (failedCandidate != null) {
      Element candidate = failedCandidate;
      failedCandidate = null;
      ObjectNode error = object();
      ArrayNode candidates = error.putObject("error").put("kind", "element_not_found")
          .put("detail", "No scripted element matched").put("url", url).putArray("candidates");
      ObjectNode suggestion = object();
      suggestion.set("element", bundle(candidate));
      candidates.add(suggestion.put("score", 0.9).put("text", candidate.text));
      throw new SimDevice.Failure("failed", "Could not find " + candidate.label, error);
    }
    Element located = locate(in);
    if (located != null) return located;
    JsonNode strategies = in.path("element").path("strategies");
    // As the extension does: elements of the same kind become suggestions, never acted on.
    ObjectNode error = object().put("kind", "element_not_found")
        .put("detail", "No scripted element matched").put("url", url);
    String tag = in.path("element").path("fingerprint").path("tag").asText(null);
    ArrayNode candidates = error.putArray("candidates");
    for (Element element : page(url).elements) {
      if (candidates.size() >= 5) break;
      boolean sameRole = tag != null ? tag.equals(element.role) : false;
      for (JsonNode strategy : strategies) {
        sameRole |= "role".equals(strategy.path("by").asText())
            && element.role.equals(strategy.path("role").asText());
      }
      if (!sameRole) continue;
      ObjectNode suggestion = candidates.addObject();
      suggestion.set("element", bundle(element));
      suggestion.put("score", 0.8).put("text", element.text.isEmpty() ? element.name : element.text);
    }
    if (candidates.isEmpty()) error.remove("candidates");
    throw new SimDevice.Failure("failed", "Could not find the scripted element",
        object().set("error", error));
  }

  private Element locate(JsonNode in) {
    for (JsonNode strategy : in.path("element").path("strategies")) {
      for (Element element : page(url).elements) {
        String by = strategy.path("by").asText();
        if ("role".equals(by) && element.role.equals(strategy.path("role").asText())
            && element.name.equals(strategy.path("name").asText())) return element;
        if ("label".equals(by) && element.label.equals(strategy.path("value").asText())) return element;
        if ("text".equals(by) && element.text.equals(strategy.path("value").asText())) return element;
      }
    }
    return null;
  }

  private Element firstElement() {
    if (!page(url).elements.isEmpty()) return page(url).elements.get(0);
    throw new SimDevice.Failure("failed", "The scripted page has no elements");
  }

  private ObjectNode bundle(Element element) {
    ObjectNode bundle = object().put("label", element.label);
    bundle.putArray("strategies").add(object().put("by", "role")
        .put("role", element.role).put("name", element.name));
    bundle.putObject("fingerprint").put("tag", element.role).put("text", element.text);
    return bundle;
  }

  private ObjectNode pageDetails() {
    return object().put("tabId", "tab-1").put("url", url).put("title", page(url).title);
  }

  private ObjectNode object() {
    return device.json().createObjectNode();
  }

  private static String sessionId() {
    final char[] alphabet = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
    StringBuilder id = new StringBuilder("s_");
    for (int i = 0; i < 8; i++) id.append(alphabet[RANDOM.nextInt(alphabet.length)]);
    return id.toString();
  }

  /** One URL in the fake browser, with elements kept in insertion order. */
  public static final class Page {
    private final List<Element> elements = new ArrayList<>();
    private String title;

    private Page(String url) {
      this.title = url;
    }

    public Page title(String value) {
      this.title = value;
      return this;
    }

    /** The page changed: the element with this label is gone. */
    public Page remove(String label) {
      elements.removeIf(e -> e.label.equals(label));
      return this;
    }

    public Element element(String label, String role, String name) {
      Element element = new Element(label, role, name);
      elements.add(element);
      return element;
    }
  }

  /** The small set of element facts used by contract-shaped fake action outputs. */
  public static final class Element {
    private final String label;
    private final String role;
    private final String name;
    private String text = "";
    private String value = "";
    private boolean checked;
    private final List<Map<String, Object>> rows = new ArrayList<>();
    private final List<String> items = new ArrayList<>();

    public Element(String label, String role, String name) {
      this.label = label;
      this.role = role;
      this.name = name;
    }

    public Element text(String text) { this.text = text; return this; }
    public Element value(String value) { this.value = value; return this; }
    public Element checked(boolean checked) { this.checked = checked; return this; }
    public Element row(Map<String, Object> row) { this.rows.add(Map.copyOf(row)); return this; }
    /** The items of a list this element is one of, by name ({@code browser.listItems}). */
    public Element items(String... labels) { this.items.addAll(List.of(labels)); return this; }
  }
}
