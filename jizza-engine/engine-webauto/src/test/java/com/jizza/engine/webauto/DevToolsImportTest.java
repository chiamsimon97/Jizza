package com.jizza.engine.webauto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Recorder Phase 3 (G12): Chrome DevTools Recorder recordings turned into recorded steps. */
class DevToolsImportTest {

  private static DevToolsImport.Converted convert(String steps) {
    return DevToolsImport.convert(Json.read("{\"title\":\"Checkout\",\"steps\":[" + steps + "]}"));
  }

  private static final String START = """
      {"type":"setViewport","width":1280,"height":720,"deviceScaleFactor":1,"isMobile":false,
       "hasTouch":false,"isLandscape":false},
      {"type":"navigate","url":"https://shop.example.com/","assertedEvents":[{"type":"navigation"}]}""";

  private static List<String> actions(DevToolsImport.Converted c) {
    List<String> out = new ArrayList<>();
    c.steps().forEach(s -> out.add(s.path("action").asText()));
    return out;
  }

  @Test
  void theFirstPageIsTheStartAndLaterOnesOpenInTheSameTab() {
    var c = convert(START + """
        ,{"type":"navigate","url":"https://shop.example.com/cart"}""");
    assertThat(c.title()).isEqualTo("Checkout");
    assertThat(c.startUrl()).isEqualTo("https://shop.example.com/");
    assertThat(c.steps()).hasSize(1);
    ObjectNode open = c.steps().get(0);
    assertThat(open.path("action").asText()).isEqualTo("browser.open");
    assertThat(open.path("version").asInt()).isEqualTo(2);
    assertThat(open.path("input").path("url").asText()).isEqualTo("https://shop.example.com/cart");
    assertThat(open.path("input").path("in").asText()).isEqualTo("currentTab");
    assertThat(open.path("meta").path("imported").asText()).isEqualTo("devtools");
    assertThat(c.skipped()).containsExactly("Set the window size");
    assertThat(open.path("seq").asInt()).isZero();
  }

  @Test
  void clicksKeepTheirButtonCountAndOffset() {
    var c = convert(START + """
        ,{"type":"click","selectors":[["aria/Add to cart[role=\\"button\\"]"],["#add"]],"offsetX":12.5,"offsetY":8}
        ,{"type":"doubleClick","selectors":[["#title"]],"offsetX":1,"offsetY":1}
        ,{"type":"click","button":"secondary","selectors":[["text/Open menu"]]}
        ,{"type":"click","button":"auxiliary","selectors":[["a.more"]]}""");
    assertThat(actions(c)).containsExactly("browser.click", "browser.click", "browser.click", "browser.click");
    JsonNode add = c.steps().get(0);
    assertThat(add.path("version").asInt()).isEqualTo(2);
    assertThat(add.path("label").asText()).isEqualTo("Click \"Add to cart\"");
    assertThat(add.path("input").has("button")).isFalse();
    assertThat(add.path("input").path("offset").path("x").asDouble()).isEqualTo(12.5);
    assertThat(add.path("input").path("offset").path("y").asDouble()).isEqualTo(8);
    assertThat(add.path("input").path("element").path("label").asText()).isEqualTo("Add to cart");
    assertThat(c.steps().get(1).path("input").path("clickCount").asInt()).isEqualTo(2);
    assertThat(c.steps().get(1).path("label").asText()).startsWith("Double-click");
    assertThat(c.steps().get(2).path("input").path("button").asText()).isEqualTo("right");
    assertThat(c.steps().get(3).path("input").path("button").asText()).isEqualTo("middle");
    assertThat(c.steps()).allSatisfy(s -> assertThat(s.has("disabled")).isFalse());
  }

  @Test
  void selectorsBecomeStrategiesInDevToolsOrder() {
    ObjectNode element = DevToolsImport.locator(Json.read("""
        [["aria/Email[role=\\"textbox\\"]"], ["aria/Email address"], ["#email"],
         ["xpath///*[@id=\\"email\\"]"], ["pierce/#email"], ["text/Your email"],
         ["#email"], ["unknown/thing"]]"""));
    JsonNode strategies = element.path("strategies");
    assertThat(strategies.toString()).isEqualTo("[{\"by\":\"role\",\"role\":\"textbox\",\"name\":\"Email\"},"
        + "{\"by\":\"label\",\"value\":\"Email address\"},{\"by\":\"css\",\"value\":\"#email\"},"
        + "{\"by\":\"xpath\",\"value\":\"//*[@id=\\\"email\\\"]\"},{\"by\":\"text\",\"value\":\"Your email\"}]");
    assertThat(element.path("label").asText()).isEqualTo("Email");
    assertThat(element.has("shadow")).isFalse();
    // A role with no name.
    assertThat(DevToolsImport.strategy("aria/[role=\"main\"]").toString())
        .isEqualTo("{\"by\":\"role\",\"role\":\"main\"}");
    assertThat(DevToolsImport.strategy("xpath//html/body/div").path("value").asText()).isEqualTo("/html/body/div");
    assertThat(DevToolsImport.strategy("aria/")).isNull();
    assertThat(DevToolsImport.strategy("")).isNull();
  }

  @Test
  void aChainThroughShadowRootsBecomesTheShadowChain() {
    ObjectNode element = DevToolsImport.locator(Json.read("""
        [["aria/Buy now"], ["my-app", "checkout-panel", "button.buy"],
         ["other-host", "button.buy"], ["pierce/button.buy"]]"""));
    assertThat(element.path("shadow").toString()).isEqualTo(
        "[{\"by\":\"css\",\"value\":\"my-app\"},{\"by\":\"css\",\"value\":\"checkout-panel\"}]");
    List<String> values = new ArrayList<>();
    element.path("strategies").forEach(s -> values.add(s.path("by").asText() + ":" + s.path("value").asText()));
    // The second chain goes through other hosts: it can't be followed with the first one.
    assertThat(values).containsExactly("label:Buy now", "css:button.buy");
  }

  @Test
  void typingKeysScrollingHoverWaitingAndClosing() {
    var c = convert(START + """
        ,{"type":"change","value":"Mumbai","selectors":[["aria/City"],["#city"]]}
        ,{"type":"keyDown","key":"Control"},{"type":"keyDown","key":"Shift"},{"type":"keyDown","key":"k"}
        ,{"type":"keyUp","key":"k"},{"type":"keyUp","key":"Shift"},{"type":"keyUp","key":"Control"}
        ,{"type":"keyDown","key":"Enter"},{"type":"keyUp","key":"Enter"}
        ,{"type":"scroll","x":0,"y":0}
        ,{"type":"scroll","x":0,"y":640}
        ,{"type":"scroll","x":20,"y":100,"selectors":[["#list"]]}
        ,{"type":"hover","selectors":[["aria/Account"]]}
        ,{"type":"waitForElement","selectors":[["#done"]],"visible":false,"timeout":2000}
        ,{"type":"waitForElement","selectors":[["#ok"]]}
        ,{"type":"close"}""");
    assertThat(actions(c)).containsExactly("browser.setText", "browser.sendKeys", "browser.sendKeys",
        "browser.scroll", "browser.scroll", "browser.scroll", "browser.hover", "browser.assert",
        "browser.assert", "browser.close");
    JsonNode set = c.steps().get(0).path("input");
    assertThat(set.path("text").asText()).isEqualTo("Mumbai");
    assertThat(set.path("clearFirst").asBoolean()).isTrue();
    assertThat(c.steps().get(0).path("meta").path("sensitive").asBoolean()).isFalse();
    assertThat(c.steps().get(1).path("input").path("keys").asText()).isEqualTo("Control+Shift+k");
    assertThat(c.steps().get(2).path("input").path("keys").asText()).isEqualTo("Enter");
    assertThat(c.steps().get(3).path("input").toString()).isEqualTo("{\"to\":\"top\"}");
    assertThat(c.steps().get(4).path("input").toString()).isEqualTo("{\"to\":\"by\",\"dx\":0.0,\"dy\":640.0}");
    JsonNode onList = c.steps().get(5).path("input");
    assertThat(onList.path("dx").asDouble()).isEqualTo(20);
    assertThat(onList.path("element").path("strategies").get(0).path("value").asText()).isEqualTo("#list");
    JsonNode hover = c.steps().get(6).path("input");
    assertThat(hover.path("holdMs").asInt()).isEqualTo(300);
    assertThat(hover.path("trusted").asBoolean()).isTrue();
    JsonNode gone = c.steps().get(7).path("input");
    assertThat(gone.path("check").asText()).isEqualTo("gone");
    assertThat(gone.path("timeoutMs").asInt()).isEqualTo(2000);
    JsonNode shown = c.steps().get(8).path("input");
    assertThat(shown.path("check").asText()).isEqualTo("shown");
    assertThat(shown.path("timeoutMs").asInt()).isEqualTo(5000);
    assertThat(c.steps().get(9).path("input").path("what").asText()).isEqualTo("tab");
  }

  @Test
  void aPasswordTypedIsNeverKept() {
    var c = convert(START + """
        ,{"type":"change","value":"hunter2","selectors":[["aria/Password"],["#pwd"]]}
        ,{"type":"change","value":"4321","selectors":[["input[name=pin]"]]}
        ,{"type":"change","value":"Ravi","selectors":[["#passengerName"]]}""");
    assertThat(c.steps().get(0).path("meta").path("sensitive").asBoolean()).isTrue();
    assertThat(c.steps().get(0).path("input").has("text")).isFalse();
    assertThat(c.steps().get(1).path("meta").path("sensitive").asBoolean()).isTrue();
    assertThat(c.steps().toString()).doesNotContain("hunter2").doesNotContain("4321");
    // A passenger is not a password.
    assertThat(c.steps().get(2).path("meta").path("sensitive").asBoolean()).isFalse();
    assertThat(c.steps().get(2).path("input").path("text").asText()).isEqualTo("Ravi");
  }

  @Test
  void aPopUpIsSwitchedToOnceAndBackAndAFrameStepIsTurnedOff() {
    var c = convert(START + """
        ,{"type":"click","selectors":[["#pay"]]}
        ,{"type":"click","target":"https://pay.example.com/popup","selectors":[["#card"]]}
        ,{"type":"change","target":"https://pay.example.com/popup","value":"Ravi","selectors":[["#name"]]}
        ,{"type":"click","target":"main","selectors":[["#done"]]}
        ,{"type":"click","frame":[0],"selectors":[["#inside"]]}""");
    assertThat(actions(c)).containsExactly("browser.click", "browser.switchTo", "browser.click",
        "browser.setText", "browser.switchTo", "browser.click", "browser.click");
    assertThat(c.steps().get(1).path("input").path("to").asText()).isEqualTo("popup");
    JsonNode back = c.steps().get(4).path("input");
    assertThat(back.path("to").asText()).isEqualTo("tab");
    assertThat(back.path("match").path("index").asInt()).isZero();
    JsonNode framed = c.steps().get(6);
    assertThat(framed.path("disabled").asBoolean()).isTrue();
    assertThat(framed.path("meta").path("note").asText()).isEqualTo(DevToolsImport.FRAME_NOTE);
    assertThat(framed.path("input").path("element").path("strategies").get(0).path("value").asText())
        .isEqualTo("#inside");
    List<Integer> seqs = new ArrayList<>();
    c.steps().forEach(s -> seqs.add(s.path("seq").asInt()));
    assertThat(seqs).containsExactly(0, 1, 2, 3, 4, 5, 6);
  }

  @Test
  void whatHasNoJizzaStepIsListedAndAStepWithNoUsableElementIsTurnedOff() {
    var c = convert(START + """
        ,{"type":"emulateNetworkConditions","download":1000,"upload":1000,"latency":40}
        ,{"type":"customStep","name":"mine","parameters":{}}
        ,{"type":"waitForExpression","expression":"window.ready"}
        ,{"type":"waitForExpression","expression":"window.done"}
        ,{"type":"dance"}
        ,{"type":"navigate","url":"javascript:alert(1)"}
        ,{"type":"click","selectors":[["madeup/thing"]]}""");
    assertThat(c.skipped()).containsExactly("Set the window size", "Slow down the network",
        "Run a custom step", "Run a page script", "A step Jizza can't do (dance)",
        "Open a page that is not a web address");
    assertThat(c.steps()).hasSize(1);
    JsonNode lost = c.steps().get(0);
    assertThat(lost.path("disabled").asBoolean()).isTrue();
    assertThat(lost.path("meta").path("note").asText()).isEqualTo(DevToolsImport.NO_ELEMENT_NOTE);
    assertThat(lost.path("label").asText()).isEqualTo("Click the element");
  }

  @Test
  void aRecordingThatOpensNoPageOrIsNotOneIsRefused() {
    assertThatThrownBy(() -> convert("{\"type\":\"click\",\"selectors\":[[\"#a\"]]}"))
        .isInstanceOf(ValidationException.class).hasMessageContaining("never opens a page");
    assertThat(DevToolsImport.looksLike(Json.read("{\"steps\":[{\"action\":\"browser.click\"}]}"))).isFalse();
    assertThat(DevToolsImport.looksLike(Json.read("{\"title\":\"x\"}"))).isFalse();
    assertThatThrownBy(() -> DevToolsImport.convert(Json.read("[1]")))
        .isInstanceOf(ValidationException.class);
  }
}
