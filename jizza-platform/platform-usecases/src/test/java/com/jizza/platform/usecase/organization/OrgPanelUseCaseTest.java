package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.JobStore.InsightRun;
import com.jizza.engine.api.blueprint.JobStore.PanelRun;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.OrgPanelUseCase.Station;
import com.jizza.platform.usecase.organization.OrgPanelUseCase.Wait;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The map's stations and the "Where work waits" figures, as pure functions. */
class OrgPanelUseCaseTest {

  private static final String ROUTE = """
      {"nodes":[{"id":"start","kind":"start","label":"Start","config":{}},
        {"id":"pm","kind":"stage","label":"PM","config":{}},
        {"id":"s1","kind":"side_by_side","label":"Side by side","config":{}},
        {"id":"ba","kind":"stage","label":"BA","config":{}},
        {"id":"ui","kind":"stage","label":"UI","config":{}},
        {"id":"w1","kind":"wait_for_all","label":"Wait","config":{}},
        {"id":"qa","kind":"gate","label":"QA sign-off","config":{}},
        {"id":"done","kind":"hand_back","label":"Hand back","config":{}}],
       "edges":[{"from":"start","to":"pm"},{"from":"pm","to":"s1"},{"from":"s1","to":"ba"},{"from":"s1","to":"ui"},
        {"from":"ba","to":"w1"},{"from":"ui","to":"w1"},{"from":"w1","to":"qa"},{"from":"qa","to":"done"}]}""";

  @Test
  void stationsAreTheStagesAndGatesInRouteOrderAndNextSeesThroughTheConnectors() {
    List<Station> stations = OrgPanelUseCase.stationsOf(BlueprintCodec.graph(Json.read(ROUTE)));
    assertThat(stations).extracting(Station::id).containsExactly("pm", "ba", "ui", "qa");
    assertThat(stations).extracting(Station::kind).containsExactly("stage", "stage", "stage", "gate");
    assertThat(stations.get(0).next()).containsExactly("ba", "ui");
    assertThat(stations.get(1).next()).containsExactly("qa");
    assertThat(stations.get(2).next()).containsExactly("qa");
    assertThat(stations.get(3).next()).isEmpty();
  }

  @Test
  void aRouteThatLoopsOrIsEmptyDoesNotHangOrFail() {
    String loop = """
        {"nodes":[{"id":"start","kind":"start","label":"Start","config":{}},{"id":"a","kind":"stage","label":"A","config":{}},
          {"id":"b","kind":"stage","label":"B","config":{}}],
         "edges":[{"from":"start","to":"a"},{"from":"a","to":"b"},{"from":"b","to":"a"},{"from":"a","to":"a"}]}""";
    List<Station> stations = OrgPanelUseCase.stationsOf(BlueprintCodec.graph(Json.read(loop)));
    assertThat(stations.get(0).next()).containsExactly("b");
    assertThat(stations.get(1).next()).containsExactly("a");
    assertThat(OrgPanelUseCase.stationsOf(BlueprintCodec.graph(Json.read("{\"nodes\":[],\"edges\":[]}")))).isEmpty();
  }

  private static PanelRun run(Instant entered, Instant due) {
    return new PanelRun(UUID.randomUUID(), "JOB-1", "t", "normal", false, 0, UUID.randomUUID(), 1, UUID.randomUUID(), "pm", "PM", "stage",
        "waiting", 1, null, false, entered, due);
  }

  @Test
  void aClockIsOnTrackUntilItsReminderPointDueSoonUntilPastDueAndNoneWithoutADueTime() {
    Instant entered = Instant.parse("2026-12-01T00:00:00Z");
    Instant due = Instant.parse("2026-12-01T10:00:00Z");
    var points = new WorkingClock.Points(25, 75, 100, 150);
    assertThat(OrgPanelUseCase.clockState(run(entered, due), Instant.parse("2026-12-01T05:00:00Z"), points)).isEqualTo("on_track");
    assertThat(OrgPanelUseCase.clockState(run(entered, due), Instant.parse("2026-12-01T07:30:00Z"), points)).isEqualTo("due_soon");
    assertThat(OrgPanelUseCase.clockState(run(entered, due), Instant.parse("2026-12-01T10:00:00Z"), points)).isEqualTo("past_due");
    assertThat(OrgPanelUseCase.clockState(run(entered, null), Instant.parse("2026-12-05T00:00:00Z"), points)).isEqualTo("none");
    assertThat(OrgPanelUseCase.clockState(run(due, entered), Instant.parse("2026-12-02T00:00:00Z"), points)).as("already late by date").isEqualTo("past_due");
  }

  @Test
  void theMedianIsTheMiddleOrTheMeanOfTheTwoMiddleAndNullWithoutData() {
    assertThat(OrgPanelUseCase.median(List.of())).isNull();
    assertThat(OrgPanelUseCase.median(List.of(40L))).isEqualTo(40);
    assertThat(OrgPanelUseCase.median(List.of(300L, 60L, 120L))).isEqualTo(120);
    assertThat(OrgPanelUseCase.median(List.of(60L, 240L))).isEqualTo(150);
  }

  private static InsightRun insight(UUID bp, String node, String status, String entered, String due, String done) {
    return new InsightRun(bp, node, node.toUpperCase(), status, 1, Instant.parse(entered), due == null ? null : Instant.parse(due),
        done == null ? null : Instant.parse(done));
  }

  @Test
  void theTableCountsOpenMedianPastDueAndSentBackPerStageInWorkingTime() {
    UUID bp = UUID.randomUUID();
    WorkCalendar calendar = WorkCalendar.of(null, Set.of());
    // 2026-11-30 is a Monday; 09:30-18:30 IST is 04:00-13:00 UTC.
    Instant now = Instant.parse("2026-12-02T08:00:00Z");
    Instant since = now.minusSeconds(30L * 86400);
    List<InsightRun> runs = List.of(
        insight(bp, "pm", "done", "2026-11-30T05:00:00Z", "2026-11-30T09:00:00Z", "2026-11-30T06:00:00Z"),
        insight(bp, "pm", "done", "2026-11-30T05:00:00Z", "2026-11-30T07:00:00Z", "2026-11-30T09:00:00Z"),
        insight(bp, "pm", "sent_back", "2026-11-30T05:00:00Z", null, "2026-11-30T05:30:00Z"),
        insight(bp, "pm", "waiting", "2026-12-01T05:00:00Z", "2026-12-01T06:00:00Z", null),
        insight(bp, "pm", "active", "2026-12-02T05:00:00Z", "2026-12-03T05:00:00Z", null),
        insight(bp, "ba", "queued", "2026-12-02T05:00:00Z", null, null));
    List<Wait> rows = OrgPanelUseCase.summarize(runs, Map.of(bp, "Feature idea"), calendar, now, since);
    assertThat(rows).extracting(Wait::stageId).containsExactly("pm", "ba");
    Wait pm = rows.get(0);
    assertThat(pm.blueprint()).isEqualTo("Feature idea");
    assertThat(pm.open()).isEqualTo(2);
    assertThat(pm.finished()).isEqualTo(2);
    assertThat(pm.medianWorkingMinutes()).as("60 and 240 minutes").isEqualTo(150);
    assertThat(pm.pastDue()).as("one finished late and one still open past its due time").isEqualTo(2);
    assertThat(pm.sentBack()).isEqualTo(1);
    assertThat(rows.get(1).open()).isEqualTo(1);
    assertThat(rows.get(1).medianWorkingMinutes()).isNull();
  }

  @Test
  void nothingInATableNamesAPerson() {
    // The row type carries no holder: a figure per named person cannot be built from it.
    assertThat(Wait.class.getRecordComponents()).extracting(c -> c.getName())
        .containsExactly("blueprintId", "blueprint", "stageId", "stage", "open", "medianWorkingMinutes", "finished", "pastDue", "sentBack");
    assertThat(LocalDate.of(2026, 11, 30).getDayOfWeek().getValue()).isEqualTo(1);
    assertThat(ZoneId.of("Asia/Kolkata")).isNotNull();
  }
}
