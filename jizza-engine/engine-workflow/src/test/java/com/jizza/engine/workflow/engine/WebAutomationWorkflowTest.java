package com.jizza.engine.workflow.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.enums.NodeType;
import com.jizza.engine.api.enums.RunStatus;
import com.jizza.engine.api.enums.RunStepStatus;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.graph.WorkflowEdge;
import com.jizza.engine.api.workflow.graph.WorkflowGraph;
import com.jizza.engine.api.workflow.graph.WorkflowNode;
import com.jizza.engine.persistence.entity.WorkflowRunEntity;
import com.jizza.engine.persistence.entity.WorkflowRunStepEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WebAutomationWorkflowTest {

  private static WorkflowNode node(String id, NodeType type, String config) {
    return new WorkflowNode(id, type, id, config == null ? null : Json.read(config), null);
  }

  private static WorkflowNode once(String id, String config) {
    return new WorkflowNode(id, NodeType.DEVICE_ACTION, id, Json.read(config),
        new WorkflowNode.RetryPolicy(1, 1, 1, 10));
  }

  private static WorkflowEdge edge(String from, String to) {
    return new WorkflowEdge(from, to, null);
  }

  private static WorkflowGraph line(WorkflowNode... middle) {
    java.util.ArrayList<WorkflowNode> nodes = new java.util.ArrayList<>();
    nodes.add(node("start", NodeType.TRIGGER, null));
    nodes.addAll(List.of(middle));
    nodes.add(node("finish", NodeType.END, null));
    java.util.ArrayList<WorkflowEdge> edges = new java.util.ArrayList<>();
    for (int i = 0; i < nodes.size() - 1; i++) {
      edges.add(edge(nodes.get(i).id(), nodes.get(i + 1).id()));
    }
    return new WorkflowGraph(nodes, edges);
  }

  @Test
  void sameBrowserStepsUseTheOpenedDeviceAndSessionAndAFinishedRunLeavesItOpen() {
    EngineHarness harness = new EngineHarness(line(
        node("open", NodeType.DEVICE_ACTION,
            """
            {"preset":"web","action":"browser.open","target":"sameBrowser",
             "inputs":{"url":"https://example.test"}}
            """),
        node("info", NodeType.DEVICE_ACTION,
            """
            {"preset":"web","action":"browser.pageInfo","target":"sameBrowser","inputs":{}}
            """)));
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_one");

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    var open = harness.deviceRequests.get(0);
    var info = harness.deviceRequests.get(1);
    assertThat(info.target().deviceId()).isEqualTo(open.target().deviceId() == null
        ? UUID.nameUUIDFromBytes("browser-device".getBytes(java.nio.charset.StandardCharsets.UTF_8))
        : open.target().deviceId());
    assertThat(info.input().path("session").asText()).isEqualTo("s_one");
    // No "Close browser" step, so the page stays as the run left it.
    assertThat(harness.deviceRequests).hasSize(2);
  }

  @Test
  void browserAffinityCanBeRestoredFromACheckpointOutput() {
    EngineHarness harness = new EngineHarness(line(
        node("open", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("info", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.pageInfo\",\"target\":\"sameBrowser\",\"inputs\":{}}")));
    UUID device = UUID.randomUUID();
    RunContext context = RunContext.start(Json.obj());
    context.startFrontier("open", false);
    WorkflowRunEntity run = new WorkflowRunEntity();
    run.setUserId(harness.userId);
    run.setWorkflowId(harness.workflow.getId());
    run.setVersion(1);
    run.setTriggerSource("manual");
    run.setStatus(RunStatus.RUNNING);
    run.setCurrentNode("open");
    run.setContext(context.toJson());
    harness.runs.save(run);

    WorkflowRunStepEntity checkpoint = new WorkflowRunStepEntity();
    checkpoint.setRunId(run.getId());
    checkpoint.setNodeId("open");
    checkpoint.setStatus(RunStepStatus.DONE);
    checkpoint.setAttempts(1);
    checkpoint.setStartedAt(Instant.now());
    checkpoint.setFinishedAt(Instant.now());
    checkpoint.setOutput(Json.obj().put("_browserAction", "browser.open")
        .set("_browser", Json.obj().put("deviceId", device.toString())
            .put("sessionId", "s_checkpoint")));
    harness.steps.save(checkpoint);
    harness.nextDeviceOutput = Json.obj();

    harness.engine.resumeAfterRestart(run.getId());

    var info = harness.deviceRequests.stream()
        .filter(r -> "info".equals(r.nodeId())).findFirst().orElseThrow();
    assertThat(info.target().deviceId()).isEqualTo(device);
    assertThat(info.input().path("session").asText()).isEqualTo("s_checkpoint");
  }

  @Test
  void keepBrowserOpenOnStartSuppressesTerminalCleanup() {
    WorkflowNode start = node("start", NodeType.TRIGGER, "{\"keepBrowserOpen\":true}");
    WorkflowNode open = node("open", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
            + "\"inputs\":{\"url\":\"https://example.test\"}}");
    WorkflowNode finish = node("finish", NodeType.END, null);
    EngineHarness harness = new EngineHarness(new WorkflowGraph(
        List.of(start, open, finish), List.of(edge("start", "open"), edge("open", "finish"))));
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_keep");

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.open");
  }

  @Test
  void explicitAndAnyTargetsDoNotReuseSameBrowserAffinity() {
    UUID affinityDevice = UUID.randomUUID();
    UUID explicitDevice = UUID.randomUUID();
    for (String target : List.of(explicitDevice.toString(), "any")) {
      EngineHarness harness = new EngineHarness(line(node("info", NodeType.DEVICE_ACTION,
          "{\"preset\":\"web\",\"action\":\"browser.pageInfo\",\"target\":\"" + target
              + "\",\"inputs\":{}}")));
      RunContext context = RunContext.start(Json.obj());
      context.startFrontier("start", false);
      context.setBrowser(new RunContext.Browser(affinityDevice, "s_affinity", false));
      WorkflowRunEntity run = new WorkflowRunEntity();
      run.setUserId(harness.userId);
      run.setWorkflowId(harness.workflow.getId());
      run.setVersion(1);
      run.setTriggerSource("manual");
      run.setStatus(RunStatus.RUNNING);
      run.setCurrentNode("start");
      run.setContext(context.toJson());
      harness.runs.save(run);

      harness.engine.resumeAfterRestart(run.getId());

      var request = harness.deviceRequests.stream()
          .filter(r -> "info".equals(r.nodeId())).findFirst().orElseThrow();
      assertThat(request.input().has("session")).isFalse();
      if ("any".equals(target)) {
        assertThat(request.target().capability()).isEqualTo("browser");
      } else {
        assertThat(request.target().deviceId()).isEqualTo(explicitDevice);
      }
    }
  }

  @Test
  void explicitExistingSessionIsNotOwnedByTheWorkflow() {
    UUID device = UUID.randomUUID();
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"" + device
            + "\",\"inputs\":{\"url\":\"https://example.test\",\"session\":\"s_external\"}}")));
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_external");

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.open");
  }

  @Test
  void aCloseStepIsTheOnlyCloseWhenARunFinishes() {
    EngineHarness sessionClose = new EngineHarness(line(
        node("open", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("close", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.close\",\"target\":\"sameBrowser\","
                + "\"inputs\":{}}")));
    sessionClose.deviceOutputs.put("browser.open", Json.obj().put("sessionId", "s_close"));

    sessionClose.engine.start(sessionClose.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(sessionClose.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.open", "browser.close");

    EngineHarness tabClose = new EngineHarness(line(
        node("open", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("close", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.close\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"what\":\"tab\"}}")));
    tabClose.deviceOutputs.put("browser.open", Json.obj().put("sessionId", "s_tab"));

    tabClose.engine.start(tabClose.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(tabClose.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.open", "browser.close");
    assertThat(tabClose.deviceRequests.get(1).input().path("what").asText()).isEqualTo("tab");
  }

  @Test
  void cancellationClosesAnOwnedBrowserExactlyOnce() {
    EngineHarness harness = new EngineHarness(line());
    RunContext context = RunContext.start(Json.obj());
    UUID workspaceId = UUID.randomUUID();
    context.setBrowser(new RunContext.Browser(
        UUID.randomUUID(), workspaceId, "s_cancel", true));
    WorkflowRunEntity run = new WorkflowRunEntity();
    run.setUserId(harness.userId);
    run.setWorkflowId(harness.workflow.getId());
    run.setVersion(1);
    run.setStatus(RunStatus.RUNNING);
    run.setContext(context.toJson());
    harness.runs.save(run);

    harness.engine.cancel(run.getId());
    harness.engine.cancel(run.getId());

    assertThat(harness.deviceRequests).hasSize(1);
    assertThat(harness.deviceRequests.get(0).action()).isEqualTo("browser.close");
    assertThat(harness.deviceRequests.get(0).runId()).isNull();
    assertThat(harness.deviceRequests.get(0).workspaceId()).isEqualTo(workspaceId);
  }

  @Test
  void cancellationClosesEveryOwnedBrowserSession() {
    EngineHarness harness = new EngineHarness(line());
    RunContext context = RunContext.start(Json.obj());
    context.rememberOwnedBrowser(new RunContext.Browser(UUID.randomUUID(), "s_first", true));
    context.setBrowser(new RunContext.Browser(UUID.randomUUID(), "s_second", true));
    WorkflowRunEntity run = new WorkflowRunEntity();
    run.setUserId(harness.userId);
    run.setWorkflowId(harness.workflow.getId());
    run.setVersion(1);
    run.setStatus(RunStatus.RUNNING);
    run.setContext(context.toJson());
    harness.runs.save(run);

    harness.engine.cancel(run.getId());

    assertThat(harness.deviceRequests).extracting(r -> r.input().path("session").asText())
        .containsExactlyInAnyOrder("s_first", "s_second");
  }

  @Test
  void failureClosesAnOwnedBrowser() {
    EngineHarness harness = new EngineHarness(line(once("fail",
        "{\"preset\":\"web\",\"action\":\"browser.pageInfo\",\"target\":\"sameBrowser\","
            + "\"inputs\":{},\"onFailure\":\"dead_letter\"}")));
    harness.nextDeviceStatus = com.jizza.engine.api.device.DeviceCommandStatus.FAILED;
    RunContext context = RunContext.start(Json.obj());
    context.startFrontier("fail", false);
    context.setBrowser(new RunContext.Browser(UUID.randomUUID(), "s_failure", true));
    WorkflowRunEntity run = new WorkflowRunEntity();
    run.setUserId(harness.userId);
    run.setWorkflowId(harness.workflow.getId());
    run.setVersion(1);
    run.setTriggerSource("manual");
    run.setStatus(RunStatus.RUNNING);
    run.setCurrentNode("fail");
    run.setContext(context.toJson());
    harness.runs.save(run);

    var failed = harness.engine.resumeAfterRestart(run.getId());

    assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.pageInfo", "browser.close");
  }

  @Test
  void permanentBrowserFailureDoesNotRetryButPageCrashDoes() {
    String config = """
        {"preset":"web","action":"browser.pageInfo","target":"sameBrowser","inputs":{},
         "onFailure":"dead_letter"}
        """;
    EngineHarness permanent = new EngineHarness(line(once("web", config)));
    permanent.nextDeviceStatus = com.jizza.engine.api.device.DeviceCommandStatus.FAILED;
    permanent.nextDeviceError = "Could not find the element";
    permanent.nextDeviceOutput = Json.obj().set("error",
        Json.obj().put("kind", "element_not_found").put("url", "https://example.test"));
    var failed = permanent.engine.start(
        permanent.workflow.getId(), 1, Json.obj(), "manual");
    assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
    assertThat(permanent.deviceRequests).hasSize(1);
    assertThat(permanent.run(failed.id()).getContext().path("state").path("web")
        .path("error").path("kind").asText()).isEqualTo("element_not_found");

    WorkflowNode retrying = new WorkflowNode("web", NodeType.DEVICE_ACTION, "web",
        Json.read(config), new WorkflowNode.RetryPolicy(2, 1, 1, 10));
    EngineHarness retryable = new EngineHarness(line(retrying));
    retryable.nextDeviceStatus = com.jizza.engine.api.device.DeviceCommandStatus.FAILED;
    retryable.nextDeviceOutput = Json.obj().set("error",
        Json.obj().put("kind", "page_crashed"));
    var retried = retryable.engine.start(
        retryable.workflow.getId(), 1, Json.obj(), "manual");
    assertThat(retried.status()).isEqualTo(RunStatus.FAILED);
    assertThat(retryable.deviceRequests).hasSize(2);
  }

  @Test
  void childRunsInheritBrowserUnlessTheyRequestANewSession() {
    assertChildInheritance(NodeType.SUB_WORKFLOW, false, true);
    assertChildInheritance(NodeType.SUB_WORKFLOW, true, false);
    assertChildInheritance(NodeType.FOR_EACH, false, true);
    assertChildInheritance(NodeType.FOR_EACH, true, false);
  }

  private void assertChildInheritance(NodeType childType, boolean newSession, boolean inherited) {
    EngineHarness harness = new EngineHarness(line());
    var child = harness.addWorkflow("child", line(
        node("childOpen", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"url\":\"https://child.example.test\"}}"),
        node("inspect", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.pageInfo\",\"target\":\"sameBrowser\","
                + "\"inputs\":{}}")));
    String childConfig = "{\"workflowId\":\"" + child.getId()
        + "\",\"newBrowserSession\":" + newSession
        + (childType == NodeType.FOR_EACH ? ",\"items\":\"[1]\"" : "") + "}";
    harness.workflow.setGraph(line(
        node("parentOpen", NodeType.DEVICE_ACTION,
            "{\"preset\":\"web\",\"action\":\"browser.open\",\"target\":\"sameBrowser\","
                + "\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("child", childType, childConfig)).toJson());
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_parent");

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    var open = harness.deviceRequests.stream()
        .filter(r -> "childOpen".equals(r.nodeId())).findFirst().orElseThrow();
    assertThat(open.input().path("in").asText()).isEqualTo(newSession ? "newSession" : "");
    assertThat(open.input().has("session")).isEqualTo(inherited);
    var request = harness.deviceRequests.stream()
        .filter(r -> "inspect".equals(r.nodeId())).findFirst().orElseThrow();
    assertThat(request.input().path("session").asText()).isEqualTo("s_parent");
  }

  @Test
  void webValidatorRequiresCatalogActionsAndElementLocators() {
    EngineHarness harness = new EngineHarness(line());
    WorkflowValidator validator = new WorkflowValidator();
    // The harness's production-shaped validator is exercised when starting this workflow.
    harness.workflow.setGraph(line(node("click", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"browser.click\",\"inputs\":{}}")).toJson());
    assertThatThrownBy(() -> harness.engine.start(
        harness.workflow.getId(), 1, Json.obj(), "manual"))
        .isInstanceOf(ValidationException.class)
        .hasMessage("Pick the element this step works on.");

    assertThatThrownBy(() -> validator.validate(line(node("bad", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"device.tap\",\"inputs\":{}}"))))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("available browser action");

    harness.workflow.setGraph(line(node("mixed", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"browser.click\","
            + "\"inputs\":{\"element\":\"prefix {{ input.element }}\"}}")).toJson());
    assertThatThrownBy(() -> harness.engine.start(
        harness.workflow.getId(), 1, Json.obj(), "manual"))
        .isInstanceOf(ValidationException.class)
        .hasMessage("Pick the element this step works on.");

    EngineHarness missingInput = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION,
        "{\"preset\":\"web\",\"action\":\"browser.open\",\"inputs\":{}}")));
    assertThatThrownBy(() -> missingInput.engine.start(
        missingInput.workflow.getId(), 1, Json.obj(), "manual"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("needs the input 'url'");
  }

  @Test
  void aCheckNeedsAnElementOnlyForElementChecksAndTextForTextChecks() {
    WorkflowValidator validator = new EngineHarness(line()).validator;
    validator.validate(line(node("url", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"url","text":"/orders"}}""")));
    validator.validate(line(node("mapped", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"text","text":"{{ input.total }}",
                   "element":{"strategies":[{"by":"text","value":"Total"}]}}}""")));
    assertThatThrownBy(() -> validator.validate(line(node("shown", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"shown"}}"""))))
        .isInstanceOf(ValidationException.class)
        .hasMessage("Pick the element this step works on.");
    assertThatThrownBy(() -> validator.validate(line(node("title", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"title"}}"""))))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("needs the text it expects");
  }

  private static final String CHECK_TOTAL = """
      {"preset":"web","action":"browser.assert","version":1,"target":"sameBrowser",
       "inputs":{"check":"text","text":"2,345","soft":%s,
                 "element":{"strategies":[{"by":"text","value":"Total"}]}}}
      """;

  @Test
  void aFailedCheckStopsTheRunOnceWithoutRetryOrFix() {
    WorkflowNode check = new WorkflowNode("check", NodeType.DEVICE_ACTION, "check",
        Json.read(CHECK_TOTAL.formatted(false).replace("\"version\":1,",
            "\"version\":1,\"onFailure\":\"dead_letter\",")),
        new WorkflowNode.RetryPolicy(3, 1, 1, 10));
    EngineHarness harness = new EngineHarness(line(check));
    harness.deviceFailures.put("browser.assert", Json.obj()
        .put("passed", false).put("actual", "2,400").put("waitedMs", 5000)
        .set("error", Json.obj().put("kind", "check_failed").put("url", "https://example.test")
            .put("detail", "Expected the text of \"Total\" to contain \"2,345\"")));

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.FAILED);
    assertThat(harness.deviceRequests).extracting(r -> r.action()).containsExactly("browser.assert");
    assertThat(harness.run(run.id()).getContext().path("state").path("check")
        .path("error").path("kind").asText()).isEqualTo("check_failed");
    assertThat(harness.proposedFixes).isEmpty();

    // An older browser that says the element was not found still opens no fix for a check.
    EngineHarness missing = new EngineHarness(line(once("check", CHECK_TOTAL.formatted(false))));
    com.fasterxml.jackson.databind.node.ObjectNode error = Json.obj().put("kind", "element_not_found");
    error.putArray("candidates").addObject().put("score", 0.9).put("text", "Grand total")
        .putObject("element").putArray("strategies").addObject().put("by", "text")
        .put("value", "Grand total");
    missing.deviceFailures.put("browser.assert", Json.obj().set("error", error));
    missing.engine.start(missing.workflow.getId(), 1, Json.obj(), "manual");
    assertThat(missing.proposedFixes).isEmpty();
  }

  @Test
  void aSoftCheckThatFailsLetsTheRunGoOnWithPassedFalse() {
    String note = """
        {"preset":"web","action":"browser.setText","version":1,"target":"sameBrowser",
         "inputs":{"element":{"strategies":[{"by":"text","value":"Note"}]},
                   "text":"total ok: {{ nodes.check.passed }}"}}
        """;
    EngineHarness harness = new EngineHarness(line(
        once("check", CHECK_TOTAL.formatted(true)), node("note", NodeType.DEVICE_ACTION, note)));
    harness.deviceOutputs.put("browser.assert", Json.obj()
        .put("passed", false).put("actual", "2,400").put("waitedMs", 5000));

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.assert", "browser.setText");
    assertThat(harness.deviceRequests.get(0).input().path("soft").asBoolean()).isTrue();
    assertThat(harness.deviceRequests.get(1).input().path("text").asText())
        .isEqualTo("total ok: false");
  }

  // ---- Recorder Phase 2: loops and value conditions -------------------------------------------

  private static final String LIST_ELEMENT =
      "{\"strategies\":[{\"by\":\"css\",\"value\":\"li.inv:nth-child(1)\"}]}";

  /** The steps a recorded loop repeats, as the recorder compiles them: no browser of their own. */
  private static WorkflowGraph repeatedSteps() {
    return new WorkflowGraph(List.of(
        node("start", NodeType.TRIGGER, "{\"recordedEach\":true,\"inputs\":["
            + "{\"name\":\"invoice\",\"type\":\"text\",\"required\":true},"
            + "{\"name\":\"index\",\"type\":\"number\",\"required\":false,\"default\":0},"
            + "{\"name\":\"customer\",\"type\":\"text\",\"required\":false}]}"),
        node("pick", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.clickItem\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"inputs\":{\"element\":" + LIST_ELEMENT
            + ",\"itemCss\":\"li.inv\",\"item\":\"{{ input.invoice }}\",\"by\":\"text\"}}"),
        node("note", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.setText\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"inputs\":{\"element\":" + LIST_ELEMENT
            + ",\"text\":\"{{ input.customer }} #{{ input.index }}\"}}"),
        node("end", NodeType.END, null)),
        List.of(edge("start", "pick"), edge("pick", "note"), edge("note", "end")));
  }

  /** A recording that repeats {@code child} for each invoice listed, pinned to its fingerprint. */
  private static WorkflowGraph recordedLoop(UUID child, String fingerprint) {
    return line(
        node("open", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.open\","
            + "\"version\":2,\"target\":\"sameBrowser\",\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("list", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.listItems\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"eachList\":true,\"inputs\":{\"element\":"
            + LIST_ELEMENT + ",\"itemCss\":\"li.inv\",\"max\":10}}"),
        node("each", NodeType.FOR_EACH, "{\"workflowId\":\"" + child + "\",\"items\":\"nodes.list.items\","
            + "\"inputExpr\":\"{'invoice': item.label, 'index': index, 'customer': input.customer}\","
            + "\"concurrency\":1,\"maxItems\":10,\"continueOnError\":false,\"recordedEach\":true,"
            + "\"inputName\":\"invoice\",\"childFingerprint\":\"" + fingerprint + "\"}"));
  }

  private static com.fasterxml.jackson.databind.JsonNode listed(String... labels) {
    var out = Json.obj();
    var items = out.putArray("items");
    for (int i = 0; i < labels.length; i++) {
      items.addObject().put("index", i).put("label", labels[i]).put("text", labels[i] + " text");
    }
    return out.put("count", labels.length).put("sessionId", "s_parent");
  }

  @Test
  void aRecordedLoopRunsItsStepsOncePerListedItemInTheSameBrowser() {
    EngineHarness harness = new EngineHarness(line());
    var child = harness.addWorkflow("Invoices - for each Invoice", repeatedSteps());
    child.setStatus(com.jizza.engine.api.enums.WorkflowStatus.DRAFT);
    harness.workflow.setGraph(recordedLoop(child.getId(), child.getGraphFingerprint()).toJson());
    harness.deviceOutputs.put("browser.open", Json.obj().put("sessionId", "s_parent"));
    harness.deviceOutputs.put("browser.listItems", listed("INV-1", "INV-2", "INV-3"));

    var run = harness.engine.start(harness.workflow.getId(), 1,
        Json.obj().put("customer", "Acme"), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    var picks = harness.deviceRequests.stream().filter(r -> "browser.clickItem".equals(r.action())).toList();
    assertThat(picks).extracting(r -> r.input().path("item").asText())
        .containsExactly("INV-1", "INV-2", "INV-3");
    assertThat(picks).allSatisfy(r -> assertThat(r.input().path("session").asText()).isEqualTo("s_parent"));
    assertThat(harness.deviceRequests.stream().filter(r -> "browser.setText".equals(r.action()))
        .map(r -> r.input().path("text").asText()).toList())
        .containsExactly("Acme #0", "Acme #1", "Acme #2");
    // One browser for all of it: the children open none.
    assertThat(harness.deviceRequests.stream().filter(r -> "browser.open".equals(r.action()))).hasSize(1);
    assertThat(harness.step(run.id(), "each").orElseThrow().getOutput().path("count").asInt()).isEqualTo(3);
  }

  @Test
  void aRecordedLoopsStepsRunUnattendedOnlyAsTheyWereSaved() {
    EngineHarness harness = new EngineHarness(line());
    var child = harness.addWorkflow("Invoices - for each Invoice", repeatedSteps());
    child.setStatus(com.jizza.engine.api.enums.WorkflowStatus.DRAFT);
    harness.workflow.setGraph(recordedLoop(child.getId(), child.getGraphFingerprint()).toJson());
    harness.deviceOutputs.put("browser.listItems", listed("INV-1"));

    // The recording is approved; its repeated steps, a draft, run as part of it.
    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "schedule");
    assertThat(run.status()).isEqualTo(RunStatus.DONE);

    // Changed on their own since, they are not covered by the recording's approval.
    harness.workflow.setGraph(recordedLoop(child.getId(), "another-fingerprint").toJson());
    int picked = (int) harness.deviceRequests.stream()
        .filter(r -> "browser.clickItem".equals(r.action())).count();
    var refused = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "schedule");
    assertThat(refused.status()).isNotEqualTo(RunStatus.DONE);
    assertThat(harness.step(refused.id(), "each").orElseThrow().getError()).contains("not approved");
    assertThat(harness.deviceRequests.stream().filter(r -> "browser.clickItem".equals(r.action())))
        .hasSize(picked);
  }

  @Test
  void aValueReadBeforeARecordedLoopIsGivenToEachItemsSteps() {
    EngineHarness harness = new EngineHarness(line());
    // Recorder Phase 3: the loop's steps type the fare read before the loop.
    var child = harness.addWorkflow("Invoices - for each Invoice", new WorkflowGraph(List.of(
        node("start", NodeType.TRIGGER, "{\"recordedEach\":true,\"inputs\":["
            + "{\"name\":\"invoice\",\"type\":\"text\",\"required\":true},"
            + "{\"name\":\"index\",\"type\":\"number\",\"required\":false,\"default\":0},"
            + "{\"name\":\"fare\",\"type\":\"map\",\"required\":false}]}"),
        node("amount", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.setText\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"inputs\":{\"element\":" + LIST_ELEMENT
            + ",\"text\":\"{{ input.fare.text }} = {{ input.fare.value }} for {{ input.invoice }}\"}}"),
        node("end", NodeType.END, null)),
        List.of(edge("start", "amount"), edge("amount", "end"))));
    child.setStatus(com.jizza.engine.api.enums.WorkflowStatus.DRAFT);
    harness.workflow.setGraph(line(
        node("open", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.open\","
            + "\"version\":2,\"target\":\"sameBrowser\",\"inputs\":{\"url\":\"https://example.test\"}}"),
        node("fare", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.getText\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"variable\":\"fare\",\"inputs\":{\"element\":"
            + LIST_ELEMENT + "}}"),
        node("list", NodeType.DEVICE_ACTION, "{\"preset\":\"web\",\"action\":\"browser.listItems\","
            + "\"version\":1,\"target\":\"sameBrowser\",\"eachList\":true,\"inputs\":{\"element\":"
            + LIST_ELEMENT + ",\"itemCss\":\"li.inv\",\"max\":10}}"),
        node("each", NodeType.FOR_EACH, "{\"workflowId\":\"" + child.getId() + "\",\"items\":\"nodes.list.items\","
            + "\"inputExpr\":\"{'invoice': item.label, 'index': index, 'fare': nodes.fare}\","
            + "\"concurrency\":1,\"maxItems\":10,\"continueOnError\":false,\"recordedEach\":true,"
            + "\"inputName\":\"invoice\",\"childFingerprint\":\"" + child.getGraphFingerprint() + "\"}"))
        .toJson());
    harness.deviceOutputs.put("browser.open", Json.obj().put("sessionId", "s_parent"));
    harness.deviceOutputs.put("browser.getText", Json.obj().put("text", "Rs 2,345").put("value", 2345));
    harness.deviceOutputs.put("browser.listItems", listed("INV-1", "INV-2"));

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(harness.deviceRequests.stream().filter(r -> "browser.setText".equals(r.action()))
        .map(r -> r.input().path("text").asText()).toList())
        .containsExactly("Rs 2,345 = 2345 for INV-1", "Rs 2,345 = 2345 for INV-2");
  }

  @Test
  void aValueConditionTakesItsPathFromTheSoftChecksPassed() {
    for (boolean passed : List.of(true, false)) {
      WorkflowNode check = once("check", """
          {"preset":"web","action":"browser.assert","version":1,"target":"sameBrowser","ifCheck":true,
           "inputs":{"check":"number","compare":"lte","number":3000,"soft":true,"timeoutMs":3000,
                     "element":{"strategies":[{"by":"text","value":"Fare"}]}}}""");
      WorkflowNode branch = node("when", NodeType.BRANCH,
          "{\"condition\":\"nodes.check.passed == true\",\"recordedIf\":true,\"when\":\"check\"}");
      WorkflowNode book = node("book", NodeType.DEVICE_ACTION, """
          {"preset":"web","action":"browser.click","version":2,"target":"sameBrowser",
           "inputs":{"element":{"strategies":[{"by":"text","value":"Book"}]}}}""");
      WorkflowNode done = node("done", NodeType.DEVICE_ACTION, """
          {"preset":"web","action":"browser.click","version":2,"target":"sameBrowser",
           "inputs":{"element":{"strategies":[{"by":"text","value":"Done"}]}}}""");
      EngineHarness harness = new EngineHarness(new WorkflowGraph(
          List.of(node("start", NodeType.TRIGGER, null), check, branch, book, done,
              node("finish", NodeType.END, null)),
          List.of(edge("start", "check"), edge("check", "when"),
              new WorkflowEdge("when", "book", "true"), new WorkflowEdge("when", "done", "false"),
              edge("book", "done"), edge("done", "finish"))));
      harness.deviceOutputs.put("browser.assert", Json.obj().put("passed", passed)
          .put("actual", "₹2,345").put("value", 2345).put("waitedMs", 0));

      var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

      assertThat(run.status()).isEqualTo(RunStatus.DONE);
      var clicked = harness.deviceRequests.stream().filter(r -> "browser.click".equals(r.action()))
          .map(r -> r.nodeId()).toList();
      assertThat(clicked).as("passed=" + passed)
          .isEqualTo(passed ? List.of("book", "done") : List.of("done"));
    }
  }

  @Test
  void aNumberCheckNeedsHowToCompareAndATurnedOffStepIsNotChecked() {
    WorkflowValidator validator = new EngineHarness(line()).validator;
    validator.validate(line(node("n", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"number","compare":"gte","number":"{{ nodes.fare.value }}",
                   "element":{"strategies":[{"by":"text","value":"Fare"}]}}}""")));
    assertThatThrownBy(() -> validator.validate(line(node("n", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"number","number":5,"element":{"strategies":[{"by":"text","value":"Fare"}]}}}"""))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("how to compare");
    assertThatThrownBy(() -> validator.validate(line(node("n", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"number","compare":"lt","element":{"strategies":[{"by":"text","value":"Fare"}]}}}"""))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("number to compare");
    assertThatThrownBy(() -> validator.validate(line(node("n", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.assert","target":"sameBrowser",
         "inputs":{"check":"number","compare":"lt","number":5}}"""))))
        .isInstanceOf(ValidationException.class).hasMessage("Pick the element this step works on.");
    // Too large to keep while recording: turned off, with no inputs at all.
    validator.validate(line(node("big", NodeType.DEVICE_ACTION, """
        {"preset":"web","action":"browser.click","target":"sameBrowser","disabled":true,
         "tooLarge":true,"inputs":{}}""")));
  }

  // ---- W5: locator fixes and fast replay ----------------------------------------------------

  private static final String OPEN = """
      {"preset":"web","action":"browser.open","version":2,"target":"sameBrowser",
       "inputs":{"url":"https://example.test"}}
      """;
  private static final String READ = """
      {"preset":"web","action":"browser.getText","version":1,"target":"sameBrowser",
       "inputs":{"element":{"strategies":[{"by":"text","value":"Total"}]}}}
      """;

  @Test
  void aStepThatLostItsElementHandsTheCandidatesOverForAFix() {
    EngineHarness harness = new EngineHarness(line(once("read", READ)));
    harness.nextDeviceStatus = com.jizza.engine.api.device.DeviceCommandStatus.FAILED;
    com.fasterxml.jackson.databind.node.ObjectNode error = Json.obj()
        .put("kind", "element_not_found").put("url", "https://example.test");
    error.putArray("candidates").addObject().put("score", 0.9).put("text", "Grand total")
        .putObject("element").putArray("strategies").addObject().put("by", "text")
        .put("value", "Grand total");
    harness.nextDeviceOutput = Json.obj().set("error", error);

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isNotEqualTo(RunStatus.DONE);
    assertThat(harness.proposedFixes).hasSize(1);
    var fix = harness.proposedFixes.get(0);
    assertThat(fix.nodeId()).isEqualTo("read");
    assertThat(fix.workflowId()).isEqualTo(harness.workflow.getId());
    assertThat(fix.runId()).isEqualTo(run.id());
    assertThat(fix.error().path("candidates")).hasSize(1);
  }

  @Test
  void aLostElementWithoutCandidatesOffersNoFix() {
    EngineHarness harness = new EngineHarness(line(once("read", READ)));
    harness.nextDeviceStatus = com.jizza.engine.api.device.DeviceCommandStatus.FAILED;
    harness.nextDeviceOutput = Json.obj().set("error", Json.obj().put("kind", "element_not_found"));

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(harness.proposedFixes).isEmpty();
  }

  @Test
  void fastReplayIsOffByDefault() {
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION, OPEN),
        node("read", NodeType.DEVICE_ACTION, READ)));
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_one");

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.open", "browser.getText");
  }

  @Test
  void fastReplaySendsOneBatchAndMapsEachStepsOutput() {
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION, OPEN),
        node("read", NodeType.DEVICE_ACTION, READ)));
    harness.deviceActions.setFastReplay(true);
    com.fasterxml.jackson.databind.node.ObjectNode batch = Json.obj();
    batch.putObject("steps").set("open", Json.obj().put("sessionId", "s_batch")
        .put("url", "https://example.test"));
    ((com.fasterxml.jackson.databind.node.ObjectNode) batch.get("steps"))
        .set("read", Json.obj().put("text", "Total: 12"));
    harness.deviceOutputs.put("browser.runSteps", batch);

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.runSteps");
    var sent = harness.deviceRequests.get(0).input();
    assertThat(sent.path("steps")).hasSize(2);
    assertThat(sent.path("steps").get(0).path("key").asText()).isEqualTo("open");
    assertThat(sent.path("steps").get(1).path("input").path("element").path("strategies"))
        .hasSize(1);
    var context = harness.run(run.id()).getContext();
    assertThat(context.path("nodes").path("read").path("text").asText()).isEqualTo("Total: 12");
    assertThat(context.path("nodes").path("open").path("sessionId").asText()).isEqualTo("s_batch");
  }

  @Test
  void fastReplayFallsBackToStepByStepWhenTheBrowserLacksTheAction() {
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION, OPEN),
        node("read", NodeType.DEVICE_ACTION, READ)));
    harness.deviceActions.setFastReplay(true);
    harness.unsupportedDeviceActions.add("browser.runSteps");
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_one");

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.runSteps", "browser.open", "browser.getText");
  }

  @Test
  void aBatchThatStopsPartWayRunsTheRestOneByOne() {
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION, OPEN),
        node("read", NodeType.DEVICE_ACTION, READ)));
    harness.deviceActions.setFastReplay(true);
    com.fasterxml.jackson.databind.node.ObjectNode batch = Json.obj().put("failedAt", "read");
    batch.putObject("steps").set("open", Json.obj().put("sessionId", "s_batch"));
    harness.deviceOutputs.put("browser.runSteps", batch);
    harness.deviceOutputs.put("browser.getText", Json.obj().put("text", "Total: 12"));

    var run = harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(run.status()).isEqualTo(RunStatus.DONE);
    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .containsExactly("browser.runSteps", "browser.getText");
    assertThat(harness.deviceRequests.get(1).input().path("session").asText()).isEqualTo("s_batch");
  }

  @Test
  void fastReplayLeavesModulesWithOtherStepsOrStepReferencesAlone() {
    String reads = """
        {"preset":"web","action":"browser.setText","version":1,"target":"sameBrowser",
         "inputs":{"element":{"strategies":[{"by":"text","value":"Name"}]},
                   "text":"{{ nodes.open.title }}"}}
        """;
    EngineHarness harness = new EngineHarness(line(node("open", NodeType.DEVICE_ACTION, OPEN),
        node("type", NodeType.DEVICE_ACTION, reads)));
    harness.deviceActions.setFastReplay(true);
    harness.nextDeviceOutput = Json.obj().put("sessionId", "s_one").put("title", "Hi");

    harness.engine.start(harness.workflow.getId(), 1, Json.obj(), "manual");

    assertThat(harness.deviceRequests).extracting(r -> r.action())
        .doesNotContain("browser.runSteps");
  }
}
