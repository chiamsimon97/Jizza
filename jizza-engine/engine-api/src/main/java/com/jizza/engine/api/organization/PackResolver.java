package com.jizza.engine.api.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Turns the symbolic keys of a pack (units, seats, positions and team blueprints named by their own
 * keys) into the ids of one account's rows (spec 5.9). Nothing here reads or writes storage: the caller
 * says which id each key became. A unit or team blueprint the account does not have is left without an
 * id and marked {@code chooseUnit} (or reported), which the publish check then refuses (Fixture F3).
 */
public final class PackResolver {

  private PackResolver() {}

  /** What each key of the pack became in this account; null when there is nothing for the key. */
  public interface Keys {
    UUID unit(String key);

    UUID seat(String key);

    UUID position(String key);

    UUID teamBlueprint(String key);

    String unitName(String key);
  }

  /** A stage, gate or notice whose unit or team blueprint is missing: the person must choose one. */
  public record Missing(String blueprintKey, String nodeId, String nodeName, String what, String key, String name) {}

  public record Resolved(JsonNode graph, JsonNode startRule, List<Missing> missing) {}

  public static Resolved resolve(String blueprintKey, JsonNode graph, JsonNode startRule, Keys keys) {
    List<Missing> missing = new ArrayList<>();
    ObjectNode out = graph.deepCopy();
    for (JsonNode n : out.path("nodes")) {
      if (!(n.path("config") instanceof ObjectNode c)) continue;
      String id = n.path("id").asText();
      String name = n.path("label").asText(id);
      if (c.path("target") instanceof ObjectNode t) {
        if (target(blueprintKey, id, name, t, keys, missing)) c.put("chooseUnit", t.path("chooseUnit").asText());
      }
      if (c.path("to").isArray()) {
        for (JsonNode to : c.path("to")) {
          if (to instanceof ObjectNode t) target(blueprintKey, id, name, t, keys, missing);
        }
      }
      if (c.has("positions")) {
        ArrayNode ids = Json.mapper().createArrayNode();
        for (JsonNode p : c.path("positions")) {
          UUID position = keys.position(p.asText());
          if (position != null) ids.add(position.toString());
        }
        c.set("positions", ids);
      }
      if (c.has("teamBlueprint")) {
        String team = c.remove("teamBlueprint").asText();
        UUID id2 = keys.teamBlueprint(team);
        if (id2 != null) c.put("teamBlueprintId", id2.toString());
        else missing.add(new Missing(blueprintKey, id, name, "team_blueprint", team, team));
      }
    }
    ObjectNode rule = Json.obj();
    ArrayNode positions = rule.putArray("positions");
    for (JsonNode p : startRule.path("positions")) {
      UUID position = keys.position(p.asText());
      if (position != null) positions.add(position.toString());
    }
    rule.putArray("units");
    rule.put("everyoneInScope", startRule.path("everyoneInScope").asBoolean(false));
    return new Resolved(out, rule, missing);
  }

  /** Rewrites one target in place; true when its unit is missing and was left blank. */
  private static boolean target(String bp, String nodeId, String nodeName, ObjectNode t, Keys keys, List<Missing> missing) {
    boolean blank = false;
    if (t.has("unit")) {
      String key = t.remove("unit").asText();
      UUID unit = keys.unit(key);
      if (unit != null) {
        t.put("unitId", unit.toString());
      } else {
        String name = keys.unitName(key);
        t.put("chooseUnit", name);
        missing.add(new Missing(bp, nodeId, nodeName, "unit", key, name));
        blank = true;
      }
    }
    if (t.has("seat")) {
      String key = t.remove("seat").asText();
      UUID seat = keys.seat(key);
      if (seat != null) t.put("seatId", seat.toString());
      else missing.add(new Missing(bp, nodeId, nodeName, "seat", key, key));
    }
    return blank;
  }
}
