package com.jizza.platform.api.rest;

import com.jizza.engine.api.structure.Structures;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Agent Structures: the record slots of the agents switched on (Kai, Vita, Cato), and Undo for a
 * fact from chat that was saved straight into one of them.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/structures")
public class StructureController {

  private final Structures structures;

  public StructureController(Structures structures) {
    this.structures = structures;
  }

  /** Each switched-on agent and the kinds of row it keeps. */
  @GetMapping
  public List<AgentSlots> list() {
    return structures.enabled().stream()
        .map(s -> new AgentSlots(s.agentKey(), s.agentName(), s.slots().stream()
            .map(sl -> Map.of("id", sl.id(), "label", sl.label(), "confirm", sl.confirm().name().toLowerCase(java.util.Locale.ROOT)))
            .toList()))
        .toList();
  }

  /** Reverses a fact saved from chat in the last week: the row goes (or gets its old values back). */
  @PostMapping("/undo")
  public Map<String, Boolean> undo(@Valid @RequestBody UndoRequest body) {
    structures.undo(CurrentUser.userId(), body.token());
    return Map.of("undone", true);
  }

  public record AgentSlots(String agentKey, String agentName, List<Map<String, String>> slots) {}

  public record UndoRequest(@NotBlank @Size(max = 60) String token) {}

}
