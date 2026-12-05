package com.jizza.engine.infra.intro;

import com.jizza.engine.api.intro.AreaIntroStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link AreaIntroStore} over the {@code area_intro} table. */
@Component
public class JdbcAreaIntroStore implements AreaIntroStore {

  private final JdbcTemplate jdbc;

  public JdbcAreaIntroStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, String> marks(UUID userId) {
    Map<String, String> out = new LinkedHashMap<>();
    jdbc.query("select area, status from area_intro where user_id = ? order by area",
        rs -> { out.put(rs.getString(1), rs.getString(2)); }, userId);
    return out;
  }

  @Override
  @Transactional
  public void mark(UUID userId, String area, String status) {
    jdbc.update("""
        insert into area_intro (user_id, area, status) values (?, ?, ?)
        on conflict (user_id, area) do update set status = excluded.status, updated_at = now()""",
        userId, area, status);
  }

  @Override
  @Transactional
  public void clear(UUID userId, String area) {
    jdbc.update("delete from area_intro where user_id = ? and area = ?", userId, area);
  }
}
