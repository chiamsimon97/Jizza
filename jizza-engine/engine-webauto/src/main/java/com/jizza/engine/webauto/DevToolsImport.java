package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A recording made with Chrome DevTools' Recorder panel ({@code {"title", "steps": [{"type": …}]}}),
 * turned into the steps a Jizza recording keeps, for the person to review like one they recorded.
 *
 * <p>Each DevTools step becomes at most one step here (a switch to a pop-up may come before it),
 * the same way every time. What has no Jizza step (the window size, a slower network, page
 * scripts) is left out and named, so review can say so. An element is found the ways DevTools
 * wrote down, in its order; a way the locator can't hold is dropped, and a step left with none is
 * kept turned off with a note. A step inside a frame keeps its place but is turned off too: the
 * frame can't be read from the file, so its element is picked again.
 *
 * <p>Pure on purpose: nothing here talks to a browser, a database or a model.
 */
final class DevToolsImport {

  /** What a DevTools recording comes to: its title, its start page, the steps, and what was left out. */
  record Converted(String title, String startUrl, List<ObjectNode> steps, List<String> skipped) {}

  static final String FROM = "devtools";
  static final String FRAME_NOTE = "This step was inside a frame; pick its element again";
  static final String NO_ELEMENT_NOTE = "Its element could not be read from the file; pick it again";
  private static final int MAX_TEXT = 2_000;
  private static final int MAX_STRATEGIES = 12;
  private static final Pattern ARIA_ROLE = Pattern.compile("^(.*)\\[role=\"([^\"]+)\"]$", Pattern.DOTALL);
  private static final Set<String> MODIFIERS = Set.of("Control", "Meta", "Alt", "Shift");
  /** The order a shortcut names its modifiers in: Control+Alt+Shift+Meta+K. */
  private static final List<String> MODIFIER_ORDER = List.of("Control", "Alt", "Shift", "Meta");
  /** A field DevTools wrote a secret down for: a password, a PIN, a one-time code. */
  private static final Pattern PASSWORD = Pattern.compile(
      "password|passwd|passcode|\\bpwd\\b|\\bpin\\b|\\botp\\b|one-time|secret", Pattern.CASE_INSENSITIVE);

  private DevToolsImport() {}

  /** Whether {@code file} looks like a DevTools Recorder recording. */
  static boolean looksLike(JsonNode file) {
    if (file == null || !file.isObject() || !file.path("steps").isArray()) return false;
    for (JsonNode step : file.get("steps")) {
      if (!step.isObject() || !step.path("type").isTextual()) return false;
    }
    return true;
  }

  static Converted convert(JsonNode file) {
    if (!looksLike(file)) {
      throw new ValidationException("This is not a Chrome DevTools Recorder recording");
    }
    String title = file.path("title").asText("").strip();
    Set<String> skipped = new LinkedHashSet<>();
    List<ObjectNode> out = new ArrayList<>();
    String startUrl = null;
    String target = "main";
    Set<String> held = new LinkedHashSet<>();
    for (JsonNode step : file.get("steps")) {
      String type = step.path("type").asText();
      // A step for another tab or window (a pop-up) goes there first, once per change.
      String stepTarget = step.path("target").asText("main");
      if (stepTarget.isBlank()) stepTarget = "main";
      boolean acts = !Set.of("setViewport", "emulateNetworkConditions", "customStep",
          "waitForExpression", "keyUp").contains(type);
      if (acts && !stepTarget.equals(target)) {
        out.add(switchTo(stepTarget));
        target = stepTarget;
      }
      switch (type) {
        case "setViewport" -> skipped.add("Set the window size");
        case "emulateNetworkConditions" -> skipped.add("Slow down the network");
        case "customStep" -> skipped.add("Run a custom step");
        case "waitForExpression" -> skipped.add("Run a page script");
        case "navigate" -> {
          String url = step.path("url").asText("").strip();
          if (!webAddress(url)) {
            skipped.add("Open a page that is not a web address");
          } else if (startUrl == null && out.isEmpty()) {
            // The first page opened is where the recording starts.
            startUrl = url;
          } else {
            if (startUrl == null) startUrl = url;
            ObjectNode input = Json.obj().put("url", url).put("in", "currentTab");
            out.add(step(StepCompiler.OPEN, 2, "Open " + url, input));
          }
        }
        case "click", "doubleClick" -> {
          ObjectNode input = Json.obj();
          ObjectNode element = locator(step.path("selectors"));
          input.set("element", element);
          String button = switch (step.path("button").asText("primary")) {
            case "auxiliary" -> "middle";
            case "secondary" -> "right";
            default -> "left";
          };
          if (!"left".equals(button)) input.put("button", button);
          if ("doubleClick".equals(type)) input.put("clickCount", 2);
          if (step.path("offsetX").isNumber() && step.path("offsetY").isNumber()) {
            input.putObject("offset").put("x", step.get("offsetX").asDouble())
                .put("y", step.get("offsetY").asDouble());
          }
          String verb = "doubleClick".equals(type) ? "Double-click" : "right".equals(button) ? "Right-click" : "Click";
          out.add(withElement(step("browser.click", 2, verb + " " + named(element), input), step));
        }
        case "change" -> {
          ObjectNode element = locator(step.path("selectors"));
          ObjectNode input = Json.obj();
          input.set("element", element);
          input.put("text", clip(step.path("value").asText("")));
          input.put("clearFirst", true);
          ObjectNode made = step("browser.setText", 1, "Set " + named(element), input);
          // DevTools writes a password down as typed: it is never kept, a saved login is chosen.
          if (looksSecret(step.path("selectors"), element)) {
            ((ObjectNode) made.get("meta")).put("sensitive", true);
            input.remove("text");
          }
          out.add(withElement(made, step));
        }
        case "keyDown" -> {
          String key = step.path("key").asText("");
          if (key.isEmpty()) continue;
          if (MODIFIERS.contains(key)) {
            held.add(key);
            continue;
          }
          StringBuilder keys = new StringBuilder();
          for (String modifier : MODIFIER_ORDER) {
            if (held.contains(modifier)) keys.append(modifier).append('+');
          }
          keys.append(key);
          ObjectNode input = Json.obj().put("keys", keys.toString());
          out.add(step("browser.sendKeys", 1, "Press " + keys, input));
        }
        case "keyUp" -> held.remove(step.path("key").asText(""));
        case "scroll" -> {
          double x = step.path("x").asDouble(0);
          double y = step.path("y").asDouble(0);
          ObjectNode input = Json.obj();
          if (x == 0 && y == 0) {
            input.put("to", "top");
          } else {
            input.put("to", "by").put("dx", x).put("dy", y);
          }
          boolean onElement = step.path("selectors").isArray() && !step.get("selectors").isEmpty();
          ObjectNode made;
          if (onElement) {
            ObjectNode element = locator(step.path("selectors"));
            input.set("element", element);
            made = withElement(step("browser.scroll", 1, "Scroll " + named(element), input), step);
          } else {
            made = step("browser.scroll", 1, x == 0 && y == 0 ? "Scroll to the top" : "Scroll the page", input);
          }
          out.add(made);
        }
        case "hover" -> {
          ObjectNode element = locator(step.path("selectors"));
          ObjectNode input = Json.obj();
          input.set("element", element);
          input.put("holdMs", 300).put("trusted", true);
          out.add(withElement(step("browser.hover", 1, "Hover over " + named(element), input), step));
        }
        case "waitForElement" -> {
          ObjectNode element = locator(step.path("selectors"));
          boolean gone = step.path("visible").isBoolean() && !step.get("visible").asBoolean();
          int timeout = step.path("timeout").canConvertToInt() && step.path("timeout").asInt() > 0
              ? Math.min(120_000, step.get("timeout").asInt()) : 5_000;
          ObjectNode input = Json.obj();
          input.set("element", element);
          input.put("check", gone ? "gone" : "shown").put("timeoutMs", timeout);
          String label = "Check " + named(element) + (gone ? " is gone" : " is shown");
          out.add(withElement(step(StepCompiler.ASSERT, 1, label, input), step));
        }
        case "close" -> out.add(step(StepCompiler.CLOSE, 1, "Close the tab", Json.obj().put("what", "tab")));
        default -> skipped.add("A step Jizza can't do (" + clip(type, 40) + ")");
      }
    }
    if (startUrl == null) {
      throw new ValidationException("This DevTools recording never opens a page, so Jizza can't "
          + "tell where it starts");
    }
    for (int i = 0; i < out.size(); i++) out.get(i).put("seq", i);
    return new Converted(title, startUrl, out, new ArrayList<>(skipped));
  }

  /**
   * One locator from DevTools' selectors: a list of alternatives, each a selector or a chain of
   * them through shadow roots, tried in order. The first chain's hosts become the locator's
   * shadow chain; an alternative inside another chain can't be followed and is left out.
   */
  static ObjectNode locator(JsonNode selectors) {
    ObjectNode element = Json.obj();
    ArrayNode strategies = element.putArray("strategies");
    List<String> chain = null;
    Set<String> seen = new LinkedHashSet<>();
    String label = null;
    for (JsonNode alternative : selectors.isArray() ? selectors : Json.mapper().createArrayNode()) {
      List<String> parts = new ArrayList<>();
      if (alternative.isTextual()) {
        parts.add(alternative.asText());
      } else if (alternative.isArray()) {
        for (JsonNode part : alternative) if (part.isTextual()) parts.add(part.asText());
        if (parts.size() != alternative.size()) continue;
      }
      if (parts.isEmpty()) continue;
      List<String> hosts = parts.subList(0, parts.size() - 1);
      if (!hosts.isEmpty()) {
        if (chain == null) {
          List<ObjectNode> hostStrategies = new ArrayList<>();
          for (String host : hosts) {
            ObjectNode css = css(host);
            if (css == null) {
              hostStrategies = null;
              break;
            }
            hostStrategies.add(css);
          }
          if (hostStrategies == null) continue;
          chain = new ArrayList<>(hosts);
          ArrayNode shadow = element.putArray("shadow");
          hostStrategies.forEach(shadow::add);
        } else if (!chain.equals(hosts)) {
          continue;
        }
      }
      ObjectNode strategy = strategy(parts.get(parts.size() - 1));
      if (strategy == null || !seen.add(strategy.toString())) continue;
      if (strategies.size() >= MAX_STRATEGIES) break;
      strategies.add(strategy);
      if (label == null) {
        String by = strategy.path("by").asText();
        if ("role".equals(by) && strategy.hasNonNull("name")) label = strategy.get("name").asText();
        else if ("label".equals(by) || "text".equals(by)) label = strategy.path("value").asText();
      }
    }
    if (label == null && !strategies.isEmpty()) label = strategies.get(0).path("value").asText(null);
    if (label != null && !label.isBlank()) element.put("label", clip(label.strip(), 200));
    return element;
  }

  /** One DevTools selector as a strategy, or null when the locator can't hold it. */
  static ObjectNode strategy(String selector) {
    if (selector == null) return null;
    String s = selector.strip();
    if (s.isEmpty() || s.length() > MAX_TEXT) return null;
    if (s.startsWith("aria/")) {
      String rest = s.substring(5).strip();
      Matcher role = ARIA_ROLE.matcher(rest);
      if (role.matches()) {
        String name = role.group(1).strip();
        String r = role.group(2).strip();
        if (r.isEmpty()) return null;
        ObjectNode out = Json.obj().put("by", "role").put("role", r);
        if (!name.isEmpty()) out.put("name", name);
        return out;
      }
      return rest.isEmpty() ? null : Json.obj().put("by", "label").put("value", rest);
    }
    if (s.startsWith("text/")) {
      String text = s.substring(5).strip();
      return text.isEmpty() ? null : Json.obj().put("by", "text").put("value", text);
    }
    if (s.startsWith("xpath/")) {
      String path = s.substring(6).strip();
      return path.isEmpty() ? null : Json.obj().put("by", "xpath").put("value", path);
    }
    if (s.startsWith("pierce/")) return css(s.substring(7));
    return css(s);
  }

  private static ObjectNode css(String selector) {
    String css = selector == null ? "" : selector.strip();
    if (css.isEmpty() || css.length() > MAX_TEXT) return null;
    // Another of DevTools' kinds this does not know is not CSS either.
    if (css.matches("^[a-z]+/.*") && !css.startsWith("pierce/")) return null;
    return Json.obj().put("by", "css").put("value", css);
  }

  private static ObjectNode step(String action, int version, String label, ObjectNode input) {
    ObjectNode step = Json.obj().put("seq", 0).put("action", action).put("version", version)
        .put("label", clip(label, 200));
    step.set("input", input);
    step.set("meta", Json.obj().put("sensitive", false).put("imported", FROM));
    return step;
  }

  /** A step whose element was in a frame, or could not be read, is kept turned off with a note. */
  private static ObjectNode withElement(ObjectNode step, JsonNode original) {
    ObjectNode meta = (ObjectNode) step.get("meta");
    boolean framed = original.path("frame").isArray() && !original.get("frame").isEmpty();
    if (framed) {
      step.put("disabled", true);
      meta.put("note", FRAME_NOTE);
    } else if (step.path("input").path("element").path("strategies").isEmpty()) {
      step.put("disabled", true);
      meta.put("note", NO_ELEMENT_NOTE);
    }
    return step;
  }

  private static ObjectNode switchTo(String target) {
    if ("main".equals(target)) {
      // Back to the tab the recording started in.
      ObjectNode input = Json.obj().put("to", "tab");
      input.putObject("match").put("index", 0);
      return step("browser.switchTo", 1, "Go back to the first tab", input);
    }
    return step("browser.switchTo", 1, "Switch to the pop-up", Json.obj().put("to", "popup"));
  }

  private static boolean looksSecret(JsonNode selectors, ObjectNode element) {
    if (PASSWORD.matcher(element.path("label").asText("")).find()) return true;
    for (JsonNode alternative : selectors.isArray() ? selectors : Json.mapper().createArrayNode()) {
      String text = alternative.isTextual() ? alternative.asText() : alternative.toString();
      if (PASSWORD.matcher(text).find()) return true;
    }
    return false;
  }

  private static String named(ObjectNode element) {
    String label = element.path("label").asText("").strip();
    if (label.isEmpty()) return "the element";
    return "\"" + clip(label, 80) + "\"";
  }

  private static boolean webAddress(String url) {
    try {
      java.net.URI uri = java.net.URI.create(url);
      return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
          && uri.getHost() != null;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static String clip(String text) {
    return clip(text, 10_000);
  }

  private static String clip(String text, int max) {
    return text.length() > max ? text.substring(0, max) : text;
  }
}
