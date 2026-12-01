package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Level;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.organization.PackResolver;
import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.organization.TemplateCatalog.Pack;
import com.jizza.engine.api.util.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Installs a template pack into an account (spec 2.11, 5.9). The pack is a reviewed file; installing
 * copies it into the account's own rows with new ids and {@code template_origin} set, in one transaction.
 * Into an empty account it builds the whole tree and publishes the blueprints; in merge mode it adds
 * positions and blueprints only, as drafts, and never moves a unit or a person. It sends no invitation,
 * adds no holiday and never marks the account: the plan is the account's own field, checked here.
 */
@Service
public class TemplateInstallUseCase {

  public static final String EMPTY = "empty";
  public static final String MERGE = "merge";

  /** A pack as listed to someone who may install it. */
  public record PackView(String key, int version, String plan, String name, String description, int units,
                         int levels, int positions, int seats, int blueprints, boolean fitsThisAccount,
                         boolean installedBefore) {}

  public record Listing(List<PackView> packs, boolean accountIsEmpty, String accountPlan) {}

  private final OrgGuard guard;
  private final OrgStore org;
  private final BlueprintStore blueprints;
  private final BlueprintUseCase blueprintUseCase;
  private final OrgPositionUseCase positionUseCase;
  private final OrgSettingsUseCase settingsUseCase;
  private final TemplateCatalog catalog;
  private final TemplateCatalog.Store store;

  public TemplateInstallUseCase(OrgGuard guard, OrgStore org, BlueprintStore blueprints,
                                BlueprintUseCase blueprintUseCase, OrgPositionUseCase positionUseCase,
                                OrgSettingsUseCase settingsUseCase, TemplateCatalog catalog,
                                TemplateCatalog.Store store) {
    this.guard = guard;
    this.org = org;
    this.blueprints = blueprints;
    this.blueprintUseCase = blueprintUseCase;
    this.positionUseCase = positionUseCase;
    this.settingsUseCase = settingsUseCase;
    this.catalog = catalog;
    this.store = store;
  }

  @Transactional(readOnly = true)
  public Listing list(Access access) {
    var ctx = guard.member(access);
    String plan = plan(ctx);
    var done = store.installs(ctx.workspaceId());
    List<PackView> out = new ArrayList<>();
    for (Pack p : catalog.packs()) {
      JsonNode c = p.content();
      int seats = 0;
      for (JsonNode u : c.path("units")) seats += u.path("seats").size();
      out.add(new PackView(p.key(), p.version(), p.plan(), p.name(), p.description(), c.path("units").size(),
          c.path("levels").size(), c.path("positions").size(), seats, c.path("blueprints").size(),
          p.plan().equals(plan), done.stream().anyMatch(i -> i.packKey().equals(p.key()))));
    }
    boolean empty = org.settings(ctx.workspaceId()).isEmpty() || isEmpty(ctx.workspaceId());
    return new Listing(out, empty, plan);
  }

  @Transactional(readOnly = true)
  public List<TemplateCatalog.Install> installs(Access access) {
    return store.installs(guard.enabled(access).workspaceId());
  }

  /** Installs {@code key}; {@code mode} is {@code empty} (the default) or {@code merge}. Returns the report. */
  @Transactional
  public JsonNode install(Access access, String key, String mode) {
    var ctx = guard.member(access);
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Pack pack = catalog.pack(key == null ? "" : key).orElseThrow(() -> new NotFoundException("Template", key));
    if (!pack.plan().equals(plan(ctx))) {
      throw new ConflictException("The " + pack.name() + " pack installs into " + article(pack.plan()) + " account, not "
          + article(plan(ctx)) + " one.");
    }
    String how = mode == null || mode.isBlank() ? EMPTY : mode.trim().toLowerCase(Locale.ROOT);
    if (!how.equals(EMPTY) && !how.equals(MERGE)) throw new ValidationException("The mode is 'empty' or 'merge'.");
    if (org.settings(ws).isEmpty()) settingsUseCase.enable(access);
    if (how.equals(EMPTY) && !isEmpty(ws)) {
      throw new ConflictException("This account already has people, positions or blueprints. Install in merge mode "
          + "to add the pack's positions and blueprints as drafts.");
    }
    Run run = new Run(ctx, pack, how);
    JsonNode report = how.equals(EMPTY) ? run.installEmpty() : run.merge();
    store.record(ws, pack.key(), pack.version(), how, ctx.userId(), report);
    guard.changed(ctx, "template_installed", pack.key() + "@" + pack.version(), null, report);
    return report;
  }

  // ── The account ───────────────────────────────────────────────────────────

  private static String plan(OrgGuard.Ctx ctx) {
    return ctx.member().workspaceType().name().toLowerCase(Locale.ROOT);
  }

  private static String article(String plan) {
    return plan.equals("family") ? "a Family" : "an Organization";
  }

  /** Nothing but the root unit: no other unit, seat, position or blueprint. */
  private boolean isEmpty(UUID ws) {
    return org.units(ws).stream().noneMatch(u -> u.active() && !u.kind().isRoot())
        && org.seats(ws).stream().noneMatch(Seat::active)
        && org.positions(ws).stream().noneMatch(Position::active)
        && blueprints.blueprints(ws).stream().allMatch(b -> AdhocUseCase.KIND.equals(b.kind()));
  }

  // ── One install ───────────────────────────────────────────────────────────

  private final class Run implements PackResolver.Keys {
    final OrgGuard.Ctx ctx;
    final UUID ws;
    final Pack pack;
    final JsonNode content;
    final String mode;
    final Map<String, UUID> units = new HashMap<>();
    final Map<String, String> unitNames = new HashMap<>();
    final Map<String, UUID> seats = new HashMap<>();
    final Map<String, UUID> positions = new HashMap<>();
    final Map<String, UUID> teams = new HashMap<>();
    final Map<Integer, UUID> levels = new HashMap<>();
    final ObjectNode created = Json.obj();
    final ArrayNode skipped = Json.mapper().createArrayNode();
    final ArrayNode chooseUnit = Json.mapper().createArrayNode();
    final ArrayNode notPublished = Json.mapper().createArrayNode();
    final Map<String, Integer> counts = new HashMap<>();

    Run(OrgGuard.Ctx ctx, Pack pack, String mode) {
      this.ctx = ctx;
      this.ws = ctx.workspaceId();
      this.pack = pack;
      this.content = pack.content();
      this.mode = mode;
      for (JsonNode u : content.path("units")) unitNames.put(u.path("key").asText(), u.path("name").asText());
    }

    String origin(String item) {
      return TemplateCatalog.origin(pack.key(), pack.version(), item);
    }

    void count(String what) {
      counts.merge(what, 1, Integer::sum);
    }

    void skip(String kind, String name, String reason) {
      skipped.addObject().put("kind", kind).put("name", name).put("reason", reason);
    }

    // PackResolver.Keys
    @Override public UUID unit(String key) { return units.get(key); }

    @Override public UUID seat(String key) { return seats.get(key); }

    @Override public UUID position(String key) { return positions.get(key); }

    @Override public UUID teamBlueprint(String key) { return teams.get(key); }

    @Override public String unitName(String key) { return unitNames.getOrDefault(key, key); }

    // ── Into an empty account ───────────────────────────────────────────────

    JsonNode installEmpty() {
      var settings = org.settings(ws).orElseThrow();
      org.updateSettings(ws, content.path("calendar"), settings.agentsMayRead(), settings.agentsMayRemember(),
          settings.escalation(), settings.jobPrefix());
      replaceLevels();
      Unit root = org.root(ws).orElseThrow(() -> new NotFoundException("Unit", "root"));
      units.put(rootKey(), root.id());
      count("units");
      Map<String, UUID> heads = new HashMap<>();
      for (JsonNode u : content.path("units")) {
        String ukey = u.path("key").asText();
        UnitKind kind = UnitKind.of(u.path("kind").asText());
        UUID id = root.id();
        if (!u.path("root").asBoolean(false)) {
          Unit made = org.insertUnit(ws, units.get(u.path("parent").asText()), kind, u.path("name").asText(),
              units.size(), origin("unit:" + ukey));
          id = made.id();
          units.put(ukey, id);
          count("units");
        }
      }
      for (JsonNode p : content.path("positions")) createPosition(p);
      for (JsonNode u : content.path("units")) {
        UUID unitId = units.get(u.path("key").asText());
        int sort = 0;
        UUID first = null;
        for (JsonNode s : u.path("seats")) {
          Seat seat = org.insertSeat(ws, unitId, positions.get(s.path("position").asText()), s.path("title").asText(),
              null, null, null, sort++, origin("seat:" + s.path("key").asText()));
          seats.put(s.path("key").asText(), seat.id());
          if (first == null) first = seat.id();
          count("seats");
        }
        heads.put(u.path("key").asText(), first);
      }
      for (JsonNode u : content.path("units")) {
        String head = u.path("head").asText("first");
        UUID headSeat = head.equals("none") ? null : head.equals("first") ? heads.get(u.path("key").asText()) : seats.get(head);
        if (headSeat == null) continue;
        Unit current = org.unit(ws, units.get(u.path("key").asText())).orElseThrow();
        org.updateUnit(ws, current.id(), current.kind(), current.name(), current.sort(), headSeat);
      }
      installBlueprints(true);
      return report();
    }

    String rootKey() {
      for (JsonNode u : content.path("units")) if (u.path("root").asBoolean(false)) return u.path("key").asText();
      throw new IllegalStateException("The pack has no root unit.");
    }

    /** The account's default ladder is replaced by the pack's while no position uses a level. */
    void replaceLevels() {
      for (Level l : org.levels(ws)) org.deleteLevel(ws, l.id());
      for (JsonNode l : content.path("levels")) {
        Level made = org.insertLevel(ws, l.path("rank").asInt(), l.path("name").asText(),
            GrantScope.of(l.path("scope").asText()));
        levels.put(made.rank(), made.id());
        count("levels");
      }
    }

    // ── Merge ───────────────────────────────────────────────────────────────

    JsonNode merge() {
      List<Unit> existing = org.units(ws).stream().filter(Unit::active).toList();
      for (JsonNode u : content.path("units")) {
        String name = u.path("name").asText();
        Unit match = u.path("root").asBoolean(false) ? existing.stream().filter(x -> x.kind().isRoot()).findFirst().orElse(null)
            : existing.stream().filter(x -> x.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (match != null) units.put(u.path("key").asText(), match.id());
      }
      for (Level l : org.levels(ws)) levels.put(l.rank(), l.id());
      for (JsonNode l : content.path("levels")) {
        if (levels.containsKey(l.path("rank").asInt())) continue;
        Level made = org.insertLevel(ws, l.path("rank").asInt(), l.path("name").asText(), GrantScope.of(l.path("scope").asText()));
        levels.put(made.rank(), made.id());
        count("levels");
      }
      List<Position> current = org.positions(ws).stream().filter(Position::active).toList();
      for (JsonNode p : content.path("positions")) {
        String name = p.path("name").asText();
        String item = origin("position:" + p.path("key").asText());
        Position match = current.stream().filter(x -> item.equals(x.templateOrigin())).findFirst()
            .or(() -> current.stream().filter(x -> x.name().equalsIgnoreCase(name)).findFirst()).orElse(null);
        if (match != null) {
          positions.put(p.path("key").asText(), match.id());
          skip("position", name, item.equals(match.templateOrigin()) ? "already installed from this pack" : "a position with this name exists");
        } else {
          createPosition(p);
        }
      }
      installBlueprints(false);
      return report();
    }

    void createPosition(JsonNode p) {
      UUID level = levels.get(p.path("level").asInt());
      Position made = org.insertPosition(ws, p.path("name").asText(), level, GrantScope.of(p.path("scope").asText()),
          positionUseCase.checkGrants(p.path("grants")), origin("position:" + p.path("key").asText()));
      positions.put(p.path("key").asText(), made.id());
      count("positions");
    }

    // ── Blueprints ──────────────────────────────────────────────────────────

    /** Team blueprints first, so a stage that opens one points at a blueprint that exists. */
    void installBlueprints(boolean publish) {
      List<Blueprint> current = blueprints.blueprints(ws);
      for (String kind : List.of("team", "company")) {
        for (JsonNode b : content.path("blueprints")) {
          if (!b.path("kind").asText().equals(kind)) continue;
          installBlueprint(b, publish, current);
        }
      }
    }

    void installBlueprint(JsonNode b, boolean publish, List<Blueprint> current) {
      String bkey = b.path("key").asText();
      String name = b.path("name").asText();
      String item = origin("blueprint:" + bkey);
      Blueprint match = current.stream().filter(x -> !x.archived()).filter(x -> item.equals(x.templateOrigin())
          || x.name().equalsIgnoreCase(name)).findFirst().orElse(null);
      if (match != null) {
        teams.put(bkey, match.id());
        skip("blueprint", name, item.equals(match.templateOrigin()) ? "already installed from this pack" : "a blueprint with this name exists");
        return;
      }
      var resolved = PackResolver.resolve(bkey, b.path("graph"), b.path("startRule"), this);
      UUID owner = b.path("kind").asText().equals("team") ? units.get(b.path("owner").asText()) : null;
      if (owner == null) owner = org.root(ws).orElseThrow().id();
      Blueprint made = blueprints.insertBlueprint(ws, owner, name, b.path("description").asText(""),
          b.path("kind").asText(), b.path("prefix").asText(), resolved.startRule(), b.path("allowConfidential").asBoolean(false),
          item, ctx.userId(), ctx.actorName());
      var checked = blueprintUseCase.report(ws, made, resolved.graph(), b.path("startForm"), b.path("handBack"));
      var report = Json.toNode(checked);
      blueprints.saveDraft(ws, made.id(), resolved.graph(), b.path("startForm"), b.path("handBack"), Json.obj(), report);
      teams.put(bkey, made.id());
      count("blueprints");
      count(b.path("kind").asText().equals("team") ? "teamBlueprints" : "companyBlueprints");
      for (PackResolver.Missing m : resolved.missing()) {
        chooseUnit.addObject().put("blueprint", name).put("step", m.nodeName()).put("needs", m.what()).put("choose", m.name());
      }
      if (publish && checked.publishable()) {
        blueprints.publishDraft(ws, made.id(), ctx.userId(), ctx.actorName(), report);
        count("published");
      } else {
        count("drafts");
        if (publish) notPublished.addObject().put("blueprint", name).put("reason", "the publish check found a problem");
      }
      createRepeats(b, made);
    }

    void createRepeats(JsonNode b, Blueprint made) {
      for (JsonNode r : b.path("repeats")) {
        UUID seat = seats.get(r.path("seat").asText());
        if (seat == null) {
          skip("repeat", r.path("title").asText(), "the seat it posts from is not in this account");
          continue;
        }
        store.insertRepeat(ws, made.id(), r.path("title").asText(), r.path("startValues"), seat, r.path("schedule"),
            null, false, origin("repeat:" + b.path("key").asText()), ctx.userId());
        count("repeats");
      }
    }

    // ── The report ──────────────────────────────────────────────────────────

    JsonNode report() {
      ObjectNode r = Json.obj();
      r.put("pack", pack.key()).put("version", pack.version()).put("mode", mode).put("at", Instant.now().toString());
      ObjectNode c = r.putObject("created");
      for (String k : List.of("units", "levels", "positions", "seats", "blueprints", "companyBlueprints",
          "teamBlueprints", "published", "drafts", "repeats")) {
        c.put(k, counts.getOrDefault(k, 0));
      }
      r.set("skipped", skipped);
      r.set("chooseUnit", chooseUnit);
      r.set("notPublished", notPublished);
      r.put("invitationsSent", 0);
      r.put("holidaysAdded", 0);
      return r;
    }
  }
}
