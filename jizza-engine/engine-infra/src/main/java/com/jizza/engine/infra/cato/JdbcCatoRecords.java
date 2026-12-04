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
      "cato_certification");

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
        union select user_id from cato_certification order by 1""", UUID.class);
  }
}
