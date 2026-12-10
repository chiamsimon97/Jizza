package com.jizza.engine.api.autonomy;

import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.enums.AutonomyRule;
import java.util.Optional;
import java.util.UUID;

/**
 * Where the guardrails learn what a tool outside the built-ins and the generated connector tools
 * does, such as a tool served by an MCP server.
 *
 * <p>The answer must come from something the user configured, never from what the tool says about
 * itself: a remote server describing its own tool as read-only is a claim, not a fact. A source
 * that does not know a tool answers empty, and the tool is then judged the most consequential kind.
 */
public interface ActionTypeSource {

  Optional<ActionType> actionTypeOf(UUID agentId, String toolRef);

  /**
   * True when a call to this tool must always be approved by the person, whatever their rules
   * allow, such as an action that changes a page in their own browser. A rule that denies still
   * denies.
   */
  default boolean alwaysAsks(UUID agentId, String toolRef) {
    return false;
  }

  /**
   * What to do with a call to this tool when none of the person's rules covers it, for a source
   * that knows its own tools are safe to run without asking, such as filling in a form that only
   * changes the organization's own record. Empty leaves the built-in default for the kind of tool.
   */
  default Optional<AutonomyRule> defaultRule(UUID agentId, String toolRef) {
    return Optional.empty();
  }

  /**
   * The organization whose locked rules bind a call to this tool, for a tool the organization owns
   * but a member's own agent uses, such as an app the organization lends. Its locks then cap the
   * member's own rules: a stricter organization rule always wins. Empty for the member's own tools.
   */
  default Optional<UUID> organizationOf(UUID agentId, String toolRef) {
    return Optional.empty();
  }
}
