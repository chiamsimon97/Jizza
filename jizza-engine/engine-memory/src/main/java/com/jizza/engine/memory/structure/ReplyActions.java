package com.jizza.engine.memory.structure;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.jizza.engine.api.activity.Activity;
import com.jizza.engine.api.memory.MemoryLearner;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.util.Json;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Adds cards to a reply after it was sent: the "Saved to Cato" chips and the forms that facts in
 * the user's message became. They are kept on the reply's message, so they show again when the
 * chat is reopened, and pushed to the open chat as a {@code message.actions} event of the job.
 */
@Component
public class ReplyActions {

  private static final Logger log = LoggerFactory.getLogger(ReplyActions.class);

  /** The job event the chat listens for. */
  public static final String EVENT = "message.actions";

  private final JdbcTemplate jdbc;

  public ReplyActions(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void add(MemoryLearner.Turn turn, List<UiAction> actions) {
    if (actions.isEmpty() || turn.userMessageId() == null) return;
    ArrayNode added = DefaultStructures.actions(actions);
    try {
      // The reply to this message: the assistant message of the same job, else the first one after it.
      int n = jdbc.update("""
          update messages set metadata = jsonb_set(coalesce(metadata, '{}'::jsonb), '{actions}',
                 coalesce(metadata -> 'actions', '[]'::jsonb) || cast(? as jsonb))
          where id = (
            select r.id from messages r join messages u on u.id = ?
            where r.conversation_id = u.conversation_id and r.role = 'assistant'
              and ((u.job_id is not null and r.job_id = u.job_id) or r.created_at >= u.created_at)
            order by (u.job_id is not null and r.job_id = u.job_id) desc, r.created_at
            limit 1)""", Json.write(added), turn.userMessageId());
      if (n == 0) log.debug("No reply found for message {} to add cards to", turn.userMessageId());
    } catch (RuntimeException e) {
      log.warn("Could not keep the cards on the reply to {}", turn.userMessageId(), e);
    }
    Activity.emit(EVENT, null, null, p -> p.set("actions", added));
  }
}
