package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Organization mode, phase 5: how the organization's Jobs reached apps lately, for the Jobs
 * overview. Counts come from the evidence members' agents leave on Jobs when they hand a stage back
 * ({@code apps_reached}) and from uses of the organization's lent connections ({@code app_used}).
 * Only for people who may see insights; no Job titles or contents are returned.
 */
@Service
public class OrgReachSummaryUseCase {

  /** One app and way, with its calls. */
  public record AppLine(String app, String method, int calls) {}

  public record Summary(int days, int jobs, Map<String, Integer> byMethod, List<AppLine> apps, int lentUses,
                        int lentFailures) {}

  private static final int MAX_EVENTS = 5000;

  private final OrgGuard guard;
  private final OrgAccess access;
  private final JobStore jobs;
  private final boolean enabled;

  public OrgReachSummaryUseCase(OrgGuard guard, OrgAccess access, JobStore jobs,
                                @Value("${jizza.org-mode.enabled:false}") boolean enabled) {
    this.guard = guard;
    this.access = access;
    this.jobs = jobs;
    this.enabled = enabled;
  }

  @Transactional(readOnly = true)
  public Summary summary(Access who, int days) {
    if (!enabled) throw new NotFoundException("Account", who.workspaceId());
    guard.enabled(who);
    if (!access.can(who, Permissions.ORG_INSIGHTS_VIEW)) {
      throw new PermissionDeniedException(Permissions.ORG_INSIGHTS_VIEW, "organization insights");
    }
    int span = Math.max(1, Math.min(days, 90));
    List<JobStore.Event> events = jobs.eventsOfKinds(who.workspaceId(), List.of(JobEvidence.EVENT, "app_used"),
        Instant.now().minus(Duration.ofDays(span)), MAX_EVENTS);
    return summarize(span, events);
  }

  static Summary summarize(int days, List<JobStore.Event> events) {
    Map<String, Integer> byMethod = new LinkedHashMap<>();
    Map<String, AppLine> apps = new LinkedHashMap<>();
    Set<UUID> jobIds = new HashSet<>();
    int lent = 0;
    int lentFailed = 0;
    for (JobStore.Event e : events) {
      JsonNode p = e.payload();
      if (p == null) continue;
      if ("app_used".equals(e.kind())) {
        lent++;
        if (!p.path("ok").asBoolean(true)) lentFailed++;
        continue;
      }
      jobIds.add(e.jobId());
      for (JsonNode a : p.path("apps")) {
        String app = a.path("app").asText("");
        String method = a.path("method").asText("");
        int calls = Math.max(0, a.path("calls").asInt(0));
        if (app.isEmpty() || method.isEmpty()) continue;
        byMethod.merge(method, calls, Integer::sum);
        apps.merge(app + "|" + method, new AppLine(app, method, calls),
            (x, y) -> new AppLine(x.app(), x.method(), x.calls() + y.calls()));
      }
    }
    List<AppLine> lines = new ArrayList<>(apps.values());
    lines.sort((a, b) -> Integer.compare(b.calls(), a.calls()));
    return new Summary(days, jobIds.size(), byMethod, lines.subList(0, Math.min(10, lines.size())), lent, lentFailed);
  }
}
