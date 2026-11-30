package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.authz.PermissionCatalog;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.security.authz.JsonPermissionCatalog;
import com.jizza.platform.usecase.organization.JobFacts.FieldFact;
import com.jizza.platform.usecase.organization.JobFacts.QueuedClaim;
import com.jizza.platform.usecase.organization.JobFacts.StageFact;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Fixture D (spec section 10), "Who sees what", on an in-memory snapshot of Acme Soft with the
 * positions and grants of Appendix A.2 and the real ceilings of {@code permissions.json}: every cell
 * of the table, the salary-band column, and the rules that follow it.
 */
class OrgFixtureDTest {

  private final AcmeSoft acme = new AcmeSoft();
  private final PermissionCatalog catalog = new JsonPermissionCatalog();
  private final OrgSnapshot snapshot = acme.snapshot();

  private UUID seat(String unit, String title) {
    return acme.s(unit, title).id();
  }

  private UUID unit(String name) {
    return acme.u(name).id();
  }

  private Effective who(String person) {
    return OrgGrants.effective(snapshot, acme.user(person),
        (role, permission) -> catalog.granted(role, WorkspaceType.ORGANIZATION).contains(permission));
  }

  /** JOB-1042 at Engineering: PM, BA and UI done, the Engineering stage open with Vikram. */
  private JobFacts job1042() {
    UUID anyone = null;
    return new JobFacts(UUID.nameUUIDFromBytes("JOB-1042".getBytes()), null, false, acme.user("Sanjay Iyer"),
        seat("Delivery", "Delivery Manager"),
        Set.of(acme.user("Sanjay Iyer"), acme.user("Priya Nair"), acme.user("Rohit Bansal"),
            acme.user("Arjun Das"), acme.user("Vikram Shah")),
        List.of(new StageFact("pm", unit("Product management"), seat("Product management", "PM Head"),
                acme.user("Priya Nair"), "done"),
            new StageFact("ba", unit("Business analysis"), seat("Business analysis", "Business Analyst"),
                acme.user("Rohit Bansal"), "done"),
            new StageFact("ui", unit("UI team"), seat("UI team", "UI Designer"), acme.user("Arjun Das"), "done"),
            new StageFact("engineering", unit("Engineering"), seat("Engineering", "Engineering Head"),
                acme.user("Vikram Shah"), "active")),
        List.of());
  }

  /** ENG-2207, child of 1042: Head triage done by Vikram; Backend with Meera, Frontend with Neha. */
  private JobFacts eng2207() {
    return new JobFacts(UUID.nameUUIDFromBytes("ENG-2207".getBytes()), job1042().jobId(), false,
        acme.user("Vikram Shah"), seat("Engineering", "Engineering Head"),
        Set.of(acme.user("Vikram Shah"), acme.user("Meera Joshi"), acme.user("Neha Gupta")),
        List.of(new StageFact("triage", unit("Engineering"), seat("Engineering", "Engineering Head"),
                acme.user("Vikram Shah"), "done"),
            new StageFact("backend", unit("Backend squad"), seat("Backend squad", "Senior Software Engineer"),
                acme.user("Meera Joshi"), "active"),
            new StageFact("frontend", unit("Frontend squad"), seat("Frontend squad", "Team Head"),
                acme.user("Neha Gupta"), "active")),
        List.of());
  }

  /** JOB-1060, confidential, posted by Sanjay, the current stage held by Vikram. */
  private JobFacts job1060() {
    return new JobFacts(UUID.nameUUIDFromBytes("JOB-1060".getBytes()), null, true, acme.user("Sanjay Iyer"),
        seat("Delivery", "Delivery Manager"), Set.of(acme.user("Sanjay Iyer"), acme.user("Vikram Shah")),
        List.of(new StageFact("review", unit("Engineering"), seat("Engineering", "Engineering Head"),
            acme.user("Vikram Shah"), "active")), List.of());
  }

  /** HR-077, posted by Lakshmi: IT setup with Joseph and Team welcome with Divya, side by side. */
  private JobFacts hr077() {
    return new JobFacts(UUID.nameUUIDFromBytes("HR-077".getBytes()), null, false, acme.user("Lakshmi Pillai"),
        seat("HR", "HR Head"), Set.of(acme.user("Lakshmi Pillai"), acme.user("Joseph Thomas"),
            acme.user("Divya Menon")),
        List.of(new StageFact("it_setup", unit("IT and systems"), seat("IT and systems", "System Admin"),
                acme.user("Joseph Thomas"), "active"),
            new StageFact("team_welcome", unit("QA team"), seat("QA team", "QA Lead"),
                acme.user("Divya Menon"), "active"),
            new StageFact("hr_close", unit("HR"), seat("HR", "HR Head"), null, "waiting")),
        List.of());
  }

  private FieldFact salaryBand() {
    return new FieldFact("salary_band", Set.of("hr_close"), acme.user("Lakshmi Pillai"));
  }

  private ViewLevel level(String person, JobFacts job) {
    JobFacts parent = job.parentJobId() == null ? null : job1042();
    List<JobFacts> children = job.jobId().equals(job1042().jobId()) ? List.of(eng2207()) : List.of();
    return OrgVisibility.viewLevel(snapshot, who(person), job, parent, children);
  }

  /** One row of the spec's table: the four views and the salary band. */
  private record Row(String person, ViewLevel j1042, ViewLevel e2207, ViewLevel j1060, ViewLevel hr077,
                     Boolean salary) {}

  private static final ViewLevel F = ViewLevel.FULL;
  private static final ViewLevel P = ViewLevel.PROGRESS;
  private static final ViewLevel B = ViewLevel.BRIEF;
  private static final ViewLevel N = ViewLevel.NONE;

  private List<Row> table() {
    return List.of(
        new Row("Anita Rao", F, F, F, F, true),
        new Row("Sanjay Iyer", F, P, F, N, null),
        new Row("Priya Nair", F, P, N, N, null),
        new Row("Vikram Shah", F, F, F, F, false),
        new Row("Ravi Kumar", B, F, N, N, null),
        new Row("Meera Joshi", B, F, N, N, null),
        new Row("Rahul Singh", N, N, N, N, null),
        new Row("Divya Menon", N, N, N, F, false),
        new Row("Lakshmi Pillai", N, N, N, F, true),
        new Row("Joseph Thomas", N, N, N, F, false),
        new Row("Nikhil Verma", N, N, N, N, null));
  }

  @Test
  void everyCellOfFixtureDsTable() {
    List<String> wrong = new ArrayList<>();
    for (Row row : table()) {
      check(wrong, row.person(), "JOB-1042", row.j1042(), level(row.person(), job1042()));
      check(wrong, row.person(), "ENG-2207", row.e2207(), level(row.person(), eng2207()));
      check(wrong, row.person(), "JOB-1060", row.j1060(), level(row.person(), job1060()));
      check(wrong, row.person(), "HR-077", row.hr077(), level(row.person(), hr077()));
      if (row.salary() != null) {
        boolean shown = OrgVisibility.fieldVisible(who(row.person()), hr077(), salaryBand());
        if (shown != row.salary()) wrong.add(row.person() + " HR-077 salary band: expected "
            + (row.salary() ? "shown" : "hidden") + " but was " + (shown ? "shown" : "hidden"));
      }
    }
    assertThat(wrong).as("cells of Fixture D that differ from the spec").isEmpty();
  }

  private static void check(List<String> wrong, String person, String job, ViewLevel expected, ViewLevel actual) {
    if (expected != actual) wrong.add(person + " on " + job + ": expected " + expected + " but was " + actual);
  }

  @Test
  void theFixtureTableHasTheElevenPeopleOfTheSpecAndOnlyFullAndProgressJobsAreListed() {
    assertThat(table()).hasSize(11);
    // Brief-only jobs are not in lists: JOB-1042 is a link on ENG-2207 for Meera and Ravi.
    assertThat(level("Meera Joshi", job1042()).listed()).isFalse();
    assertThat(level("Ravi Kumar", job1042()).listed()).isFalse();
    assertThat(level("Sanjay Iyer", eng2207()).listed()).isTrue();
    assertThat(level("Meera Joshi", eng2207()).listed()).isTrue();
  }

  @Test
  void confidentialJob1060IsForItsParticipantsAndTheOwnerAndNoScopeReachesIt() {
    // Vikram's subtree covers Engineering, where its stage runs, and still only participation counts for others.
    assertThat(OrgVisibility.full(snapshot, who("Vikram Shah"), job1060())).isTrue();
    // A head whose scope reaches the unit but who is no participant: Priya has no scope there; use Team Head Ravi
    // on a confidential job with a stage in Backend squad.
    JobFacts inBackend = new JobFacts(UUID.randomUUID(), null, true, acme.user("Sanjay Iyer"), null,
        Set.of(acme.user("Sanjay Iyer")),
        List.of(new StageFact("fix", unit("Backend squad"), seat("Backend squad", "Team Head"),
            acme.user("Ravi Kumar"), "active")), List.of());
    assertThat(OrgVisibility.full(snapshot, who("Vikram Shah"), inBackend)).as("scope never reaches it").isFalse();
    assertThat(OrgVisibility.full(snapshot, who("Ravi Kumar"), inBackend)).as("he holds its stage").isTrue();
    assertThat(OrgVisibility.full(snapshot, who("Anita Rao"), inBackend)).isTrue();
    // Nobody with Full on a confidential child's parent gets Progress on the child.
    JobFacts secretChild = new JobFacts(UUID.randomUUID(), job1042().jobId(), true, acme.user("Vikram Shah"), null,
        Set.of(acme.user("Vikram Shah")), List.of(), List.of());
    assertThat(OrgVisibility.viewLevel(snapshot, who("Sanjay Iyer"), secretChild, job1042(), List.of()))
        .isEqualTo(ViewLevel.NONE);
  }

  @Test
  void aStageNotReachedYetGivesNobodyAView() {
    // Divya's scope is the QA team, but ENG-2207 has no stage there: she has no view of it (the table says so),
    // and once QA sign-off is reached she has Full.
    assertThat(level("Divya Menon", eng2207())).isEqualTo(ViewLevel.NONE);
    List<StageFact> stages = new ArrayList<>(eng2207().stages());
    stages.add(new StageFact("qa", unit("QA team"), seat("QA team", "QA Lead"), acme.user("Divya Menon"), "active"));
    JobFacts reached = new JobFacts(eng2207().jobId(), eng2207().parentJobId(), false, acme.user("Vikram Shah"),
        seat("Engineering", "Engineering Head"), eng2207().participantUserIds(), stages, List.of());
    assertThat(OrgVisibility.viewLevel(snapshot, who("Divya Menon"), reached, job1042(), List.of()))
        .isEqualTo(ViewLevel.FULL);
    // A skipped stage is not a stage that ran, and nor is one still waiting for its turn.
    for (String status : List.of("skipped", "waiting")) {
      List<StageFact> notRun = new ArrayList<>(eng2207().stages());
      notRun.add(new StageFact("qa", unit("QA team"), seat("QA team", "QA Lead"), null, status));
      JobFacts job = new JobFacts(eng2207().jobId(), eng2207().parentJobId(), false, acme.user("Vikram Shah"),
          seat("Engineering", "Engineering Head"), eng2207().participantUserIds(), notRun, List.of());
      assertThat(OrgVisibility.viewLevel(snapshot, who("Divya Menon"), job, job1042(), List.of()))
          .as(status).isEqualTo(ViewLevel.NONE);
    }
  }

  @Test
  void whoCouldClaimAQueuedStageHasBriefUntilItIsClaimed() {
    UUID pmHead = acme.positions.get("PM Head").id();
    UUID productManager = acme.positions.get("Product Manager").id();
    JobFacts queued = new JobFacts(UUID.randomUUID(), null, false, acme.user("Sanjay Iyer"),
        seat("Delivery", "Delivery Manager"), Set.of(acme.user("Sanjay Iyer")),
        List.of(new StageFact("pm", unit("Product management"), null, null, "queued")),
        List.of(new QueuedClaim(unit("Product management"), false, Set.of(pmHead, productManager))));
    assertThat(OrgVisibility.viewLevel(snapshot, who("Karan Mehta"), queued, null, List.of())).isEqualTo(ViewLevel.BRIEF);
    // Karan's own unit scope would reach the stage, but an unclaimed stage gives a scope only Brief.
    assertThat(OrgVisibility.viewLevel(snapshot, who("Priya Nair"), queued, null, List.of())).isEqualTo(ViewLevel.BRIEF);
    assertThat(OrgVisibility.viewLevel(snapshot, who("Rahul Singh"), queued, null, List.of())).isEqualTo(ViewLevel.NONE);
    // Once claimed the stage is reached, and Karan's unit scope (Product management) gives him Full; Rahul still has nothing.
    JobFacts claimed = new JobFacts(queued.jobId(), null, false, acme.user("Sanjay Iyer"), queued.postedFromSeatId(),
        queued.participantUserIds(),
        List.of(new StageFact("pm", unit("Product management"), seat("Product management", "PM Head"),
            acme.user("Priya Nair"), "active")), List.of());
    assertThat(OrgVisibility.viewLevel(snapshot, who("Karan Mehta"), claimed, null, List.of())).isEqualTo(ViewLevel.FULL);
    assertThat(OrgVisibility.viewLevel(snapshot, who("Rahul Singh"), claimed, null, List.of())).isEqualTo(ViewLevel.NONE);
  }

  @Test
  void aJobPostedFromASeatFollowsTheSeatsNewHolder() {
    JobFacts job = new JobFacts(UUID.randomUUID(), null, false, UUID.randomUUID(), seat("Frontend squad", "Software Engineer"),
        Set.of(), List.of(), List.of());
    // Rahul holds the seat the job was posted from, so he has Full even though he did not post it.
    assertThat(OrgVisibility.viewLevel(snapshot, who("Rahul Singh"), job, null, List.of())).isEqualTo(ViewLevel.FULL);
    assertThat(OrgVisibility.viewLevel(snapshot, who("Aditya Kulkarni"), job, null, List.of())).isEqualTo(ViewLevel.NONE);
  }

  @Test
  void anAdminWithNoSeatSeesTheStructureAndNoJob() {
    Effective nikhil = who("Nikhil Verma");
    assertThat(nikhil.permissions()).containsExactlyInAnyOrderElementsOf(Permissions.ORG_ADMIN_STRUCTURE);
    assertThat(nikhil.holds(Permissions.ORG_TREE_VIEW)).isTrue();
    assertThat(nikhil.holds(Permissions.ORG_TREE_MANAGE)).isTrue();
    assertThat(nikhil.holds(Permissions.JOB_VIEW_SCOPE)).isFalse();
    assertThat(nikhil.holds(Permissions.JOB_POST)).isFalse();
    for (JobFacts job : List.of(job1042(), eng2207(), job1060(), hr077())) {
      assertThat(OrgVisibility.viewLevel(snapshot, nikhil, job, null, List.of())).isEqualTo(ViewLevel.NONE);
    }
    var scope = JobVisibilitySql.scope(snapshot, nikhil, acme.workspace);
    assertThat(scope.owner()).isFalse();
    assertThat(scope.org() || !scope.pathPrefixes().isEmpty() || !scope.unitIds().isEmpty() || scope.seatScope())
        .as("no job scope at all").isFalse();
  }

  @Test
  void theOwnerHoldsEveryBlueprintsPermissionAtScopeOrgWithoutAPosition() {
    Effective anita = who("Anita Rao");
    assertThat(anita.permissions()).containsExactlyInAnyOrderElementsOf(Permissions.ORG);
    assertThat(anita.grants()).allSatisfy(g -> assertThat(g.scope()).isEqualTo(GrantScope.ORG));
    assertThat(anita.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("QA team"))).isTrue();
  }

  @Test
  void aPositionNeverGivesMoreThanTheAccountRoleAllows() {
    // Karan is a user; give his position the power to change the tree.
    Position productManager = acme.positions.get("Product Manager");
    var grants = productManager.grants().deepCopy();
    ((com.fasterxml.jackson.databind.node.ArrayNode) grants).addObject().put("permission", "org_tree_manage");
    Position boosted = new Position(productManager.id(), productManager.workspaceId(), productManager.name(),
        productManager.levelId(), productManager.scope(), grants, "active", null, 0);
    Map<String, Position> positions = new LinkedHashMap<>(acme.positions);
    positions.put("Product Manager", boosted);
    OrgSnapshot withBoost = OrgSnapshot.of(acme.roles, acme.units.values(), acme.seats.values(), positions.values());
    Effective karan = OrgGrants.effective(withBoost, acme.user("Karan Mehta"),
        (role, p) -> catalog.granted(role, WorkspaceType.ORGANIZATION).contains(p));
    assertThat(karan.holds(Permissions.ORG_TREE_MANAGE)).isFalse();
    assertThat(karan.blocked()).singleElement().satisfies(b -> {
      assertThat(b.permission()).isEqualTo(Permissions.ORG_TREE_MANAGE);
      assertThat(b.positionName()).isEqualTo("Product Manager");
      assertThat(b.reason()).contains("user").contains("does not allow");
    });
    // The same position held by an Admin would give it (an Admin already holds it at org scope).
    assertThat(who("Joseph Thomas").holds(Permissions.ORG_TREE_MANAGE)).isTrue();
  }

  @Test
  void hrHeadsSeatPowerTakesEffectOnlyForAnAccountAdmin() {
    Effective lakshmi = who("Lakshmi Pillai");
    assertThat(lakshmi.of(Permissions.ORG_SEATS_MANAGE)).isNotEmpty()
        .anySatisfy(g -> assertThat(g.source()).isEqualTo(OrgGrants.Source.POSITION));
    // The same position in a `user` account role: the grant is blocked.
    Map<UUID, WorkspaceRole> roles = new java.util.HashMap<>(acme.roles);
    roles.put(acme.user("Lakshmi Pillai"), WorkspaceRole.USER);
    OrgSnapshot asUser = OrgSnapshot.of(roles, acme.units.values(), acme.seats.values(), acme.positions.values());
    Effective demoted = OrgGrants.effective(asUser, acme.user("Lakshmi Pillai"),
        (role, p) -> catalog.granted(role, WorkspaceType.ORGANIZATION).contains(p));
    assertThat(demoted.holds(Permissions.ORG_SEATS_MANAGE)).isFalse();
    assertThat(demoted.blocked()).extracting(b -> b.permission()).contains(Permissions.ORG_SEATS_MANAGE);
  }

  @Test
  void aSuperAdminWhoIsNotAMemberHasNoGrantsAndNoView() {
    UUID superAdmin = UUID.randomUUID();
    Effective none = OrgGrants.effective(snapshot, superAdmin,
        (role, p) -> catalog.granted(role, WorkspaceType.ORGANIZATION).contains(p));
    assertThat(none.member()).isFalse();
    assertThat(none.grants()).isEmpty();
    for (JobFacts job : List.of(job1042(), eng2207(), job1060(), hr077())) {
      assertThat(OrgVisibility.viewLevel(snapshot, none, job, null, List.of())).isEqualTo(ViewLevel.NONE);
      assertThat(OrgVisibility.full(snapshot, none, job)).isFalse();
    }
    assertThat(OrgVisibility.fieldVisible(none, hr077(), salaryBand())).isFalse();
  }

  @Test
  void scopeRunsFromTheSeatsUnit() {
    Effective ravi = who("Ravi Kumar");
    assertThat(ravi.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("Backend squad"))).isTrue();
    assertThat(ravi.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("Frontend squad"))).isFalse();
    Effective meera = who("Meera Joshi");
    assertThat(meera.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("Backend squad"))).as("unit scope").isTrue();
    assertThat(meera.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("Engineering"))).isFalse();
    Effective rahul = who("Rahul Singh");
    assertThat(rahul.holds(Permissions.JOB_VIEW_SCOPE)).isTrue();
    assertThat(rahul.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("Frontend squad")))
        .as("a seat scope covers no unit, only stages on the person's own seat").isFalse();
    Effective vikram = who("Vikram Shah");
    assertThat(vikram.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("QA team"))).isTrue();
    assertThat(vikram.coversUnit(Permissions.JOB_VIEW_SCOPE, snapshot, unit("HR"))).isFalse();
  }

  @Test
  void theVisibleJobsPredicateIsBuiltFromTheSameScope() {
    var priya = JobVisibilitySql.scope(snapshot, who("Priya Nair"), acme.workspace);
    assertThat(priya.pathPrefixes()).containsExactly(acme.u("Product management").path());
    var predicate = JobVisibilitySql.listed(priya, "j");
    assertThat(predicate.sql()).contains("j.workspace_id = :ws").contains("j.posted_by_user_id = :uid")
        .contains("org_job_participant").contains("u.path like :prefix0")
        .contains("j.confidential = false").contains("pj.id = j.parent_job_id")
        .contains("r.status not in ('skipped', 'queued', 'waiting')");
    assertThat(predicate.params()).containsEntry("uid", acme.user("Priya Nair"))
        .containsEntry("prefix0", acme.u("Product management").path() + "%").containsKey("seatIds");

    var anita = JobVisibilitySql.listed(JobVisibilitySql.scope(snapshot, who("Anita Rao"), acme.workspace), "j");
    assertThat(anita.sql()).as("the Owner sees every job").contains("true").doesNotContain("org_job_participant");
    var nobody = JobVisibilitySql.scope(snapshot, who("Nikhil Verma"), acme.workspace);
    assertThat(JobVisibilitySql.listed(nobody, "j").sql()).doesNotContain("org_unit u");
    var rahul = JobVisibilitySql.scope(snapshot, who("Rahul Singh"), acme.workspace);
    assertThat(rahul.seatScope()).isTrue();
    assertThat(JobVisibilitySql.listed(rahul, "j").sql()).contains("r.seat_id in (:seatIds)");
  }

  @Test
  void everySeatInTheFixtureHasAPositionAndEveryPositionAGrantListOrNone() {
    for (Seat s : acme.seats.values()) assertThat(snapshot.positions()).containsKey(s.positionId());
    assertThat(acme.positions.get("HR Head").grants()).hasSize(4);
    assertThat(acme.positions.get("CEO").grants()).hasSize(8);
    assertThat(Permissions.ORG).hasSize(14);
    assertThat(Permissions.ORG).allSatisfy(p -> assertThat(catalog.find(p)).isPresent());
  }
}
