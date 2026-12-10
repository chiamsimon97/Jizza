package com.jizza.engine.infra.reach;

import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.reach.ReachPinStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link ReachPinStore} over the {@code app_reach_pins} table. */
@Component
public class JdbcReachPinStore implements ReachPinStore {

  private final JdbcTemplate jdbc;

  public JdbcReachPinStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Pin> pinFor(UUID userId, String appKey) {
    List<Pin> found = jdbc.query(
        "select method, only_this from app_reach_pins where user_id = ? and app_key = ?",
        (rs, i) -> new Pin(ReachMethod.valueOf(rs.getString(1)), rs.getBoolean(2)), userId, appKey);
    return found.stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Pin> pins(UUID userId) {
    Map<String, Pin> out = new LinkedHashMap<>();
    jdbc.query("select app_key, method, only_this from app_reach_pins where user_id = ? order by app_key",
        rs -> { out.put(rs.getString(1), new Pin(ReachMethod.valueOf(rs.getString(2)), rs.getBoolean(3))); },
        userId);
    return out;
  }

  @Override
  @Transactional
  public void pin(UUID userId, String appKey, Pin pin) {
    jdbc.update("""
        insert into app_reach_pins (user_id, app_key, method, only_this) values (?, ?, ?, ?)
        on conflict (user_id, app_key) do update
          set method = excluded.method, only_this = excluded.only_this, updated_at = now()""",
        userId, appKey, pin.method().name(), pin.only());
  }

  @Override
  @Transactional
  public void clear(UUID userId, String appKey) {
    jdbc.update("delete from app_reach_pins where user_id = ? and app_key = ?", userId, appKey);
  }
}
