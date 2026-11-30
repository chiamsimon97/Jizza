package com.jizza.engine.api.blueprint;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The validator and contract checker of spec 5.2 as a contract: a pure function from a drawn
 * blueprint and what exists around it to a report that names every problem's node, field and path.
 * Saving a draft shows the report as warnings; publishing is refused while it holds an error.
 */
public interface BlueprintCheck {

  enum Severity { ERROR, WARNING }

  /** One problem. {@code path} runs from the Start step to {@code node}, as the steps' names. */
  record Problem(Severity severity, String code, String node, String field, List<String> path, String message) {}

  record Report(List<Problem> problems) {
    public Report { problems = problems == null ? List.of() : List.copyOf(problems); }

    public boolean publishable() {
      return problems.stream().noneMatch(p -> p.severity() == Severity.ERROR);
    }

    public List<Problem> errors() {
      return problems.stream().filter(p -> p.severity() == Severity.ERROR).toList();
    }
  }

  /** What the checker needs to know about a published team blueprint a stage opens. */
  record TeamBlueprint(UUID id, String name, boolean published, boolean team, Set<String> handBackKeys) {}

  /** The blueprint as drawn: its route, its start form and its hand-back contract. */
  record Definition(String name, String kind, BlueprintGraph graph, List<Field> startForm, List<Field> handBack) {}

  /** The organization around it: which units, seats, positions and team blueprints exist. */
  record Context(Set<UUID> unitIds, Set<UUID> seatIds, Set<UUID> positionIds, Map<UUID, TeamBlueprint> teamBlueprints,
                 UUID selfId) {}

  Report check(Definition definition, Context context);
}
