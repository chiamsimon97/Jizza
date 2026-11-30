package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import com.jizza.platform.usecase.organization.OrgGrants.Grant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The visible-jobs rule as a SQL predicate, so lists stay paged and fast and nothing is filtered in
 * Java (spec 5.1). It is the same rule as {@link OrgVisibility} for the levels that appear in lists
 * (Full and Progress); Brief-only jobs show as a link on another job and never in a list.
 *
 * <p>The predicate is written over the job tables of spec 4.3 ({@code org_job}, {@code org_stage_run},
 * {@code org_job_participant}) with named parameters, for a {@code NamedParameterJdbcTemplate}.
 */
public final class JobVisibilitySql {

  private JobVisibilitySql() {}

  /**
   * What the person's grants of {@code job_view_scope} add up to.
   *
   * @param pathPrefixes unit paths whose subtree is covered
   * @param unitIds units covered on their own
   * @param seatScope whether a grant reaches stages on the person's own seats
   */
  public record Scope(UUID workspaceId, UUID userId, boolean owner, Set<UUID> seatIds, boolean org,
                      List<String> pathPrefixes, Set<UUID> unitIds, boolean seatScope) {}

  public record Predicate(String sql, Map<String, Object> params) {}

  public static Scope scope(OrgSnapshot snapshot, Effective who, UUID workspaceId) {
    if (!who.member()) return new Scope(workspaceId, who.userId(), false, Set.of(), false, List.of(), Set.of(), false);
    Set<UUID> seats = new LinkedHashSet<>();
    for (Seat s : snapshot.seatsHeldBy(who.userId())) seats.add(s.id());
    boolean org = false;
    boolean seatScope = false;
    List<String> prefixes = new ArrayList<>();
    Set<UUID> units = new LinkedHashSet<>();
    for (Grant g : who.of(Permissions.JOB_VIEW_SCOPE)) {
      switch (g.scope()) {
        case ORG -> org = true;
        case SUBTREE -> {
          var unit = snapshot.units().get(g.unitId());
          if (unit != null) prefixes.add(unit.path());
        }
        case UNIT -> units.add(g.unitId());
        case SEAT -> seatScope = true;
      }
    }
    return new Scope(workspaceId, who.userId(), who.role() == WorkspaceRole.OWNER, seats, org, prefixes,
        units, seatScope);
  }

  /** Jobs the person sees in lists and on the panel: Full, or Progress as a child of a job they see in full. */
  public static Predicate listed(Scope s, String alias) {
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("ws", s.workspaceId());
    params.put("uid", s.userId());
    String full = full(s, alias, params);
    String parent = full(s, "pj", params);
    String sql = "(" + alias + ".workspace_id = :ws and (" + full + " or (" + alias + ".parent_job_id is not null"
        + " and " + alias + ".confidential = false and exists (select 1 from org_job pj"
        + " where pj.id = " + alias + ".parent_job_id and pj.workspace_id = :ws and (" + parent + ")))))";
    return new Predicate(sql, params);
  }

  /** Full: the Owner; a participant; or, when the job is not confidential, a scope that reaches a stage run. */
  static String full(Scope s, String a, Map<String, Object> params) {
    if (s.owner()) return "true";
    List<String> any = new ArrayList<>();
    any.add(a + ".posted_by_user_id = :uid");
    any.add("exists (select 1 from org_job_participant p where p.job_id = " + a + ".id and p.user_id = :uid)");
    any.add("exists (select 1 from org_stage_run r where r.job_id = " + a + ".id and r.assignee_user_id = :uid)");
    if (!s.seatIds().isEmpty()) {
      params.put("seatIds", s.seatIds());
      any.add(a + ".posted_from_seat_id in (:seatIds)");
    }
    List<String> reach = new ArrayList<>();
    if (s.org()) reach.add("true");
    for (int i = 0; i < s.pathPrefixes().size(); i++) {
      params.put("prefix" + i, s.pathPrefixes().get(i) + "%");
      reach.add("exists (select 1 from org_unit u where u.id = r.unit_id and u.path like :prefix" + i + ")");
    }
    if (!s.unitIds().isEmpty()) {
      params.put("unitIds", s.unitIds());
      reach.add("r.unit_id in (:unitIds)");
    }
    if (s.seatScope() && !s.seatIds().isEmpty()) {
      params.put("seatIds", s.seatIds());
      reach.add("r.seat_id in (:seatIds)");
    }
    if (!reach.isEmpty()) {
      any.add("(" + a + ".confidential = false and exists (select 1 from org_stage_run r where r.job_id = " + a
          + ".id and r.status not in ('skipped', 'queued', 'waiting') and (" + String.join(" or ", reach) + ")))");
    }
    return String.join(" or ", any);
  }
}
