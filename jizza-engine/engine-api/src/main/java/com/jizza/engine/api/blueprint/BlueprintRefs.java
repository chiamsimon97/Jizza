package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * What a blueprint version points at: the units, seats and positions its stages, notices and start
 * rule name, and the team blueprints its stages open. A unit, seat, position or team blueprint that
 * a published version points at cannot be archived (spec 5.8), and "where used" is read from here.
 */
public record BlueprintRefs(Set<UUID> units, Set<UUID> seats, Set<UUID> positions, Set<UUID> teamBlueprints) {

  public static BlueprintRefs of(BlueprintGraph graph, JsonNode startRule) {
    Set<UUID> units = new LinkedHashSet<>();
    Set<UUID> seats = new LinkedHashSet<>();
    Set<UUID> positions = new LinkedHashSet<>();
    Set<UUID> teams = new LinkedHashSet<>();
    for (BlueprintGraph.Node n : graph.nodes()) {
      if (n.kind() == NodeKind.STAGE || n.kind() == NodeKind.GATE) {
        BlueprintCodec.StageSpec spec = BlueprintCodec.stage(n);
        add(spec.target(), units, seats);
        positions.addAll(spec.positionIds());
        if (spec.teamBlueprintId() != null) teams.add(spec.teamBlueprintId());
      } else if (n.kind() == NodeKind.NOTIFY) {
        for (Target t : BlueprintCodec.notifyTargets(n)) add(t, units, seats);
      }
    }
    if (startRule != null) {
      units.addAll(BlueprintCodec.uuids(startRule.path("units")));
      positions.addAll(BlueprintCodec.uuids(startRule.path("positions")));
    }
    return new BlueprintRefs(units, seats, positions, teams);
  }

  private static void add(Target t, Set<UUID> units, Set<UUID> seats) {
    if (t == null) return;
    if (t.unitId() != null) units.add(t.unitId());
    if (t.seatId() != null) seats.add(t.seatId());
    for (Target.Row r : t.rows()) {
      if (r.unitId() != null) units.add(r.unitId());
      if (r.seatId() != null) seats.add(r.seatId());
    }
    if (t.defaultRow() != null) {
      if (t.defaultRow().unitId() != null) units.add(t.defaultRow().unitId());
      if (t.defaultRow().seatId() != null) seats.add(t.defaultRow().seatId());
    }
  }
}
