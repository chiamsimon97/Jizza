package com.jizza.engine.blueprint.templates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.BlueprintCheck;
import com.jizza.engine.api.blueprint.BlueprintCheck.Severity;
import com.jizza.engine.api.blueprint.BlueprintCheck.TeamBlueprint;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.organization.PackResolver;
import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.blueprint.check.DefaultBlueprintCheck;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The two packs of spec Appendix A and B: their counts, their shape, and that every blueprint passes the publish check. */
class TemplatePackTest {

  private final ClasspathTemplateCatalog catalog = new ClasspathTemplateCatalog();
  private final DefaultBlueprintCheck checker = new DefaultBlueprintCheck(new JexlSandbox());

  /** Every key of the pack becomes a random id, as an empty account would after an install. */
  private static final class Ids implements PackResolver.Keys {
    final Map<String, UUID> units = new LinkedHashMap<>();
    final Map<String, UUID> seats = new LinkedHashMap<>();
    final Map<String, UUID> positions = new LinkedHashMap<>();
    final Map<String, UUID> teams = new LinkedHashMap<>();
    final Map<String, String> names = new HashMap<>();

    Ids(JsonNode pack) {
      for (JsonNode u : pack.path("units")) {
        units.put(u.path("key").asText(), UUID.randomUUID());
        names.put(u.path("key").asText(), u.path("name").asText());
        for (JsonNode s : u.path("seats")) seats.put(s.path("key").asText(), UUID.randomUUID());
      }
      for (JsonNode p : pack.path("positions")) positions.put(p.path("key").asText(), UUID.randomUUID());
      for (JsonNode b : pack.path("blueprints")) teams.put(b.path("key").asText(), UUID.randomUUID());
    }

    @Override public UUID unit(String key) { return units.get(key); }

    @Override public UUID seat(String key) { return seats.get(key); }

    @Override public UUID position(String key) { return positions.get(key); }

    @Override public UUID teamBlueprint(String key) { return teams.get(key); }

    @Override public String unitName(String key) { return names.get(key); }
  }

  private TemplateCatalog.Pack pack(String key) {
    return catalog.pack(key).orElseThrow();
  }

  @Test
  void itFirmHasTheCountsOfAppendixA() {
    JsonNode p = pack("it-firm").content();
    assertThat(pack("it-firm").plan()).isEqualTo("organization");
    assertThat(p.path("units")).hasSize(15);
    assertThat(p.path("levels")).hasSize(5);
    assertThat(p.path("positions")).hasSize(21);
    assertThat(seats(p)).isEqualTo(23);
    assertThat(p.path("blueprints")).hasSize(7);
    assertThat(p.path("blueprints").findValues("kind").stream().filter(k -> k.asText().equals("team"))).hasSize(1);
    assertThat(p.path("calendar").toString()).contains("\"start\":\"09:30\"").contains("\"end\":\"18:30\"");
    assertThat(p.has("holidays")).isFalse();
  }

  @Test
  void familyHasTheCountsOfAppendixB() {
    JsonNode p = pack("family").content();
    assertThat(pack("family").plan()).isEqualTo("family");
    assertThat(p.path("units")).hasSize(4);
    assertThat(p.path("levels")).hasSize(3);
    assertThat(p.path("positions")).hasSize(3);
    assertThat(seats(p)).isEqualTo(4);
    assertThat(p.path("blueprints")).hasSize(4);
    assertThat(p.path("calendar").path("days")).hasSize(7);
    assertThat(p.path("calendar").path("start").asText()).isEqualTo("07:00");
    assertThat(p.path("calendar").path("end").asText()).isEqualTo("22:00");
    assertThat(p.has("holidays")).isFalse();
  }

  @Test
  void everyBlueprintOfBothPacksPassesThePublishCheck() {
    for (TemplateCatalog.Pack pack : catalog.packs()) {
      Ids ids = new Ids(pack.content());
      Map<UUID, TeamBlueprint> teams = new HashMap<>();
      for (JsonNode b : pack.content().path("blueprints")) {
        Set<String> keys = new HashSet<>();
        for (Field f : BlueprintCodec.fields(b.path("handBack"))) keys.add(f.key());
        teams.put(ids.teams.get(b.path("key").asText()),
            new TeamBlueprint(ids.teams.get(b.path("key").asText()), b.path("name").asText(), true,
                b.path("kind").asText().equals("team"), keys));
      }
      for (JsonNode b : pack.content().path("blueprints")) {
        var resolved = PackResolver.resolve(b.path("key").asText(), b.path("graph"), b.path("startRule"), ids);
        assertThat(resolved.missing()).as("%s %s", pack.key(), b.path("key").asText()).isEmpty();
        var def = new BlueprintCheck.Definition(b.path("name").asText(), b.path("kind").asText(),
            BlueprintCodec.graph(resolved.graph()), BlueprintCodec.fields(b.path("startForm")),
            BlueprintCodec.fields(b.path("handBack")));
        var report = checker.check(def, new BlueprintCheck.Context(new HashSet<>(ids.units.values()),
            new HashSet<>(ids.seats.values()), new HashSet<>(ids.positions.values()), teams,
            ids.teams.get(b.path("key").asText())));
        assertThat(report.problems().stream().filter(x -> x.severity() == Severity.ERROR).toList())
            .as("%s / %s", pack.key(), b.path("name").asText()).isEmpty();
      }
    }
  }

  @Test
  void aMissingUnitIsLeftBlankAndMarkedSoPublishingIsRefused() {
    TemplateCatalog.Pack pack = pack("it-firm");
    Ids ids = new Ids(pack.content());
    ids.units.remove("support");
    JsonNode bug = null;
    for (JsonNode b : pack.content().path("blueprints")) if (b.path("key").asText().equals("bug-or-incident")) bug = b;
    var resolved = PackResolver.resolve("bug-or-incident", bug.path("graph"), bug.path("startRule"), ids);
    assertThat(resolved.missing()).extracting(PackResolver.Missing::nodeName)
        .contains("Support triage", "Tell the heads (P1 only)");
    assertThat(resolved.missing()).allMatch(m -> m.name().equals("Support"));
    var def = new BlueprintCheck.Definition("Bug or incident", "company", BlueprintCodec.graph(resolved.graph()),
        BlueprintCodec.fields(bug.path("startForm")), BlueprintCodec.fields(bug.path("handBack")));
    var report = checker.check(def, new BlueprintCheck.Context(new HashSet<>(ids.units.values()),
        new HashSet<>(ids.seats.values()), new HashSet<>(ids.positions.values()), Map.of(), UUID.randomUUID()));
    assertThat(report.publishable()).isFalse();
    assertThat(report.errors()).extracting(BlueprintCheck.Problem::code).contains("target_missing");
  }

  @Test
  void aMalformedPackStopsStartup() {
    JsonNode bad = Json.read("{\"key\":\"x\",\"version\":1,\"plan\":\"organization\",\"name\":\"X\","
        + "\"calendar\":{\"days\":[1]},\"levels\":[],\"positions\":[],\"units\":[],\"blueprints\":[]}");
    assertThatThrownBy(() -> PackSchema.check("x", bad)).hasMessageContaining("root");
    JsonNode wrongKey = Json.read("{\"key\":\"y\"}");
    assertThatThrownBy(() -> PackSchema.check("x", wrongKey)).hasMessageContaining("file name");
  }

  private static int seats(JsonNode pack) {
    int n = 0;
    for (JsonNode u : pack.path("units")) n += u.path("seats").size();
    return n;
  }
}
