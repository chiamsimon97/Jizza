package com.jizza.engine.api.watch;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * G29: watches. A watch sits on an agent, not inside a workflow. It looks at each new item a
 * "When something new arrives" check finds, lets fixed rules filter first (who, which app, words),
 * then has the AI judge what remains and pick one of the actions the person allowed: tell me now,
 * draft a reply for approval, start a saved workflow, or save for my brief. Every decision keeps
 * its reason. Workflows stay fixed: a watch can only start one the person listed.
 */
public interface Watches {

  /** {@code op} is contains, not_contains, equals or starts_with; {@code field} a dotted path in the item. */
  record Rule(String field, String op, String value) {}

  record Watch(UUID id, UUID agentId, String agentName, String name, UUID triggerId,
               String triggerLabel, String app, List<Rule> rules, String instructions,
               List<String> actions, List<UUID> workflowIds, String sendTool, JsonNode sendArgs,
               double monthlyLimit, double spentThisMonth, boolean enabled, Instant lastDecidedAt) {}

  /** Null fields keep what is there when updating. */
  record Settings(UUID agentId, String name, UUID triggerId, List<Rule> rules, String instructions,
                  List<String> actions, List<UUID> workflowIds, String sendTool, JsonNode sendArgs,
                  Double monthlyLimit, Boolean enabled) {}

  /**
   * One item and what was done with it. {@code action} is tell, draft, workflow, brief, ignore or
   * skipped (the fixed rules let it through no further); {@code status} done, waiting (a draft
   * waiting for approval), sent, declined or failed.
   */
  record Decision(UUID id, UUID watchId, String watchName, String itemId, String summary,
                  String action, String why, String message, String draft, UUID workflowId,
                  UUID notificationId, String status, String error, Instant at) {}

  String TELL = "tell";
  String DRAFT = "draft";
  String WORKFLOW = "workflow";
  String BRIEF = "brief";
  List<String> ACTIONS = List.of(TELL, DRAFT, WORKFLOW, BRIEF);

  List<Watch> list(UUID userId);

  Watch create(UUID userId, Settings settings);

  Watch update(UUID userId, UUID watchId, Settings settings);

  void delete(UUID userId, UUID watchId);

  List<Decision> decisions(UUID userId, UUID watchId, int limit);

  /** Judges one item now, as if the check had found it, for trying a watch out. */
  Decision tryItem(UUID userId, UUID watchId, JsonNode item);
}
