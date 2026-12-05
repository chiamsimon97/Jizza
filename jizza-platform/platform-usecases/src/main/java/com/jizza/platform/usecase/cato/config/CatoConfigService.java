package com.jizza.platform.usecase.cato.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cato's settings (spec 4.3 cato_config): each key has a default; a row exists only for a key the
 * user changed. "Reset" removes the row.
 */
@Service
public class CatoConfigService {

  /** A setting: its default and the range a number may take. */
  public record Setting(String key, String label, JsonNode defaultValue, int min, int max) {}

  public record ConfigItem(String key, String label, JsonNode value, JsonNode defaultValue, boolean changed) {}

  /** {@code structures.confirm.<slotId>}: "auto" or "ask" (Cato spec 3.5). */
  public static final String CONFIRM_PREFIX = "structures.confirm.";
  public static final String AUTO = "auto";
  public static final String ASK = "ask";

  public static final Map<String, Setting> SETTINGS = new LinkedHashMap<>();
  static {
    add("reminders.cert_expiry_days", "Remind me this many days before a certificate expires", 60, 1, 365);
    add("reminders.goal_checkin_days", "Ask for a goal check-in after this many days", 30, 7, 365);
    add("reminders.learning_idle_days", "Nudge me about a course untouched for this many days", 30, 7, 365);
    add("reminders.application_follow_up_days", "Remind me to follow up on an application quiet for this many days", 7, 2, 60);
    SETTINGS.put("brag.weekly_prompt", new Setting("brag.weekly_prompt",
        "Ask me on Friday evening for wins to log this week", JsonNodeFactory.instance.booleanNode(false), 0, 0));
    // How each kind of fact said in chat is kept: saved straight away with Undo ("auto"), or put
    // in a form to check first ("ask"). Pay asks first by default.
    for (com.jizza.platform.usecase.cato.records.CatoTable t : com.jizza.platform.usecase.cato.structure.CatoWriter.KINDS) {
      String key = CONFIRM_PREFIX + com.jizza.platform.usecase.cato.structure.CatoWriter.slotId(t);
      SETTINGS.put(key, new Setting(key, t.label + " said in chat",
          JsonNodeFactory.instance.textNode(t == com.jizza.platform.usecase.cato.records.CatoTable.COMPENSATION ? ASK : AUTO), 0, 0));
    }
  }


  private static void add(String key, String label, int def, int min, int max) {
    SETTINGS.put(key, new Setting(key, label, JsonNodeFactory.instance.numberNode(def), min, max));
  }

  private static final String TABLE = "cato_config";

  private final CatoRecords records;

  public CatoConfigService(CatoRecords records) {
    this.records = records;
  }

  @Transactional(readOnly = true)
  public List<ConfigItem> list(UUID user) {
    Map<String, JsonNode> stored = stored(user);
    List<ConfigItem> out = new ArrayList<>();
    SETTINGS.values().forEach(s -> out.add(item(s, stored.get(s.key()))));
    return out;
  }

  public int number(UUID user, String key) {
    return value(user, key).asInt();
  }

  /** Whether a fact of this kind said in chat is put in a form first, rather than saved with Undo. */
  public boolean asksFirst(UUID user, com.jizza.platform.usecase.cato.records.CatoTable t) {
    return ASK.equals(value(user, CONFIRM_PREFIX + com.jizza.platform.usecase.cato.structure.CatoWriter.slotId(t)).asText());
  }

  public boolean flag(UUID user, String key) {
    return value(user, key).asBoolean();
  }

  @Transactional(readOnly = true)
  public JsonNode value(UUID user, String key) {
    Setting s = setting(key);
    JsonNode v = stored(user).get(key);
    return v == null ? s.defaultValue() : v;
  }

  @Transactional
  public ConfigItem put(UUID user, String key, JsonNode value) {
    Setting s = setting(key);
    JsonNode clean;
    if (s.defaultValue().isTextual()) {
      String v = value == null ? "" : value.asText("").strip().toLowerCase(java.util.Locale.ROOT);
      if (!AUTO.equals(v) && !ASK.equals(v)) throw new ValidationException(s.label() + ": send \"auto\" or \"ask\".");
      clean = JsonNodeFactory.instance.textNode(v);
    } else if (s.defaultValue().isBoolean()) {
      if (value == null || !value.isBoolean()) throw new ValidationException(s.label() + ": send true or false.");
      clean = value;
    } else {
      if (value == null || !value.canConvertToInt() || value.asInt() < s.min() || value.asInt() > s.max()) {
        throw new ValidationException(s.label() + ": a whole number from " + s.min() + " to " + s.max() + ".");
      }
      clean = JsonNodeFactory.instance.numberNode(value.asInt());
    }
    ObjectNode row = Json.obj().put("key", key).put("value", clean.toString());
    var existing = records.list(TABLE, user, Map.of("key", key)).stream().findFirst();
    if (existing.isPresent()) {
      records.update(TABLE, user, UUID.fromString(existing.get().path("id").asText()), Json.obj().put("value", clean.toString()));
    } else {
      records.insert(TABLE, user, row);
    }
    return item(s, clean);
  }

  @Transactional
  public ConfigItem reset(UUID user, String key) {
    Setting s = setting(key);
    records.deleteWhere(TABLE, user, Map.of("key", key));
    return item(s, null);
  }

  private Map<String, JsonNode> stored(UUID user) {
    Map<String, JsonNode> out = new LinkedHashMap<>();
    for (ObjectNode r : records.list(TABLE, user, Map.of())) out.put(r.path("key").asText(), r.path("value"));
    return out;
  }

  private static Setting setting(String key) {
    Setting s = SETTINGS.get(key);
    if (s == null) throw new NotFoundException("Setting", key);
    return s;
  }

  private static ConfigItem item(Setting s, JsonNode stored) {
    return new ConfigItem(s.key(), s.label(), stored == null ? s.defaultValue() : stored, s.defaultValue(), stored != null);
  }
}
