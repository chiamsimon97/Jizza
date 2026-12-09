package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.reach.AppWay;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.util.Json;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JobEvidenceTest {

  @Test
  void callsAreGroupedByAppAndWayAndToolsInsideJizzaAreLeftOut() {
    Map<String, Integer> calls = new LinkedHashMap<>();
    calls.put("mcp_zoho__find", 3);
    calls.put("mcp_zoho__create", 1);
    calls.put("zoho_crm_add_lead", 2);
    calls.put("memory_search", 5);
    Map<String, AppWay> ways = Map.of(
        "mcp_zoho__find", new AppWay("zoho.com", "Zoho CRM", ReachMethod.MCP),
        "mcp_zoho__create", new AppWay("zoho.com", "Zoho CRM", ReachMethod.MCP),
        "zoho_crm_add_lead", new AppWay("zoho.com", "Zoho CRM", ReachMethod.API));
    List<JobEvidence.Reached> reached = JobEvidence.summarize(calls, ways);
    assertThat(reached).containsExactly(
        new JobEvidence.Reached("Zoho CRM", "MCP connector", 4),
        new JobEvidence.Reached("Zoho CRM", "API connector", 2));
    assertThat(JobEvidence.payload("Jizza", reached).path("apps").get(0).path("calls").asInt()).isEqualTo(4);
  }

  @Test
  void theSummaryAddsUpEvidenceAndLentUses() {
    UUID job1 = UUID.randomUUID();
    UUID job2 = UUID.randomUUID();
    var reached = JobEvidence.payload("Jizza", List.of(new JobEvidence.Reached("Zoho CRM", "MCP connector", 4)));
    var reached2 = JobEvidence.payload("Jizza", List.of(new JobEvidence.Reached("Zoho CRM", "MCP connector", 1),
        new JobEvidence.Reached("IRCTC", "RPA agent", 2)));
    List<JobStore.Event> events = List.of(
        event(job1, JobEvidence.EVENT, reached), event(job2, JobEvidence.EVENT, reached2),
        event(job2, "app_used", Json.obj().put("app", "Acme Jira").put("ok", false)));
    var summary = OrgReachSummaryUseCase.summarize(7, events);
    assertThat(summary.jobs()).isEqualTo(2);
    assertThat(summary.byMethod()).containsEntry("MCP connector", 5).containsEntry("RPA agent", 2);
    assertThat(summary.apps().get(0)).isEqualTo(new OrgReachSummaryUseCase.AppLine("Zoho CRM", "MCP connector", 5));
    assertThat(summary.lentUses()).isEqualTo(1);
    assertThat(summary.lentFailures()).isEqualTo(1);
  }

  private static JobStore.Event event(UUID job, String kind, com.fasterxml.jackson.databind.JsonNode payload) {
    return new JobStore.Event(UUID.randomUUID(), job, Instant.now(), null, "Priya's Jizza", kind, null, payload);
  }
}
