package com.jizza.engine.infra.cato;

import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.infra.records.JdbcOwnedRecords;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link CatoRecords}: the owner-scoped records store over Cato's tables. */
@Component
public class JdbcCatoRecords extends JdbcOwnedRecords implements CatoRecords {

  /** Cato's tables, in export order. Later phases add theirs here. */
  public static final List<String> TABLES_IN_ORDER = List.of(
      "cato_profile", "cato_position", "cato_compensation", "cato_education", "cato_skill",
      "cato_certification", "cato_project", "cato_achievement", "cato_goal", "cato_goal_milestone",
      "cato_goal_checkin", "cato_learning_item", "cato_review", "cato_config", "cato_contact",
      "cato_cv_version", "cato_application", "cato_application_event", "cato_document",
      "cato_contact_touch", "cato_meeting", "cato_import");

  public JdbcCatoRecords(JdbcTemplate jdbc) {
    super(jdbc, TABLES_IN_ORDER, "Cato");
  }

  @Override
  public List<String> tables() {
    return TABLES_IN_ORDER;
  }

  @Override
  @Transactional(readOnly = true)
  public List<UUID> ownersWithRecords() {
    return jdbc().queryForList("""
        select user_id from cato_profile union select user_id from cato_position
        union select user_id from cato_certification union select user_id from cato_goal
        union select user_id from cato_learning_item union select user_id from cato_application
        union select user_id from cato_contact order by 1""", UUID.class);
  }

  @Override
  @Transactional
  public boolean claimReminder(UUID userId, String kind, UUID refId, String dueKey) {
    return jdbc().update("""
        insert into cato_reminder_sent (user_id, kind, ref_id, due_key) values (?, ?, ?, ?)
        on conflict (user_id, kind, ref_id, due_key) do nothing""", userId, kind, refId, dueKey) == 1;
  }
}
