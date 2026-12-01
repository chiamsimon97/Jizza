package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Checks what people type into a start form or hand back from a stage against the fields of the
 * contract (spec 2.7): the right type for each key, required ones filled, nothing the form does not ask.
 */
final class FieldValues {

  static final int TEXT_MAX = 20_000;
  static final int LIST_MAX = 100;

  private FieldValues() {}

  /** Whether the value is "not filled": missing, null, blank text or an empty list. */
  static boolean empty(JsonNode v) {
    return v == null || v.isNull() || v.isMissingNode() || (v.isTextual() && v.asText().isBlank())
        || (v.isArray() && v.isEmpty());
  }

  /**
   * @param requireAll refuse when a required field is missing (a hand-back); false for a draft
   * @return the values cleaned to the fields' types, blanks dropped
   */
  static ObjectNode validate(List<Field> fields, JsonNode values, boolean requireAll) {
    if (values == null || values.isNull()) values = Json.obj();
    if (!values.isObject()) throw new ValidationException("The values must be an object of field keys.");
    Map<String, Field> byKey = new LinkedHashMap<>();
    for (Field f : fields) byKey.put(f.key(), f);
    ObjectNode out = Json.obj();
    Set<String> seen = new HashSet<>();
    values.fields().forEachRemaining(e -> {
      Field f = byKey.get(e.getKey());
      if (f == null) throw new ValidationException("'" + e.getKey() + "' is not a field here.");
      seen.add(e.getKey());
      if (empty(e.getValue())) return;
      out.set(e.getKey(), clean(f, e.getValue()));
    });
    if (requireAll) {
      List<String> missing = fields.stream().filter(f -> f.required() && !out.has(f.key())).map(Field::label).toList();
      if (!missing.isEmpty()) throw new ValidationException("Fill in: " + String.join(", ", missing) + ".");
    }
    return out;
  }

  private static JsonNode clean(Field f, JsonNode v) {
    String what = "'" + f.key() + "'";
    switch (f.type()) {
      case TEXT, LONG_TEXT -> {
        if (!v.isTextual() || v.asText().length() > TEXT_MAX) throw new ValidationException(what + " must be text of at most " + TEXT_MAX + " characters.");
        return v;
      }
      case NUMBER, MONEY -> {
        if (!v.isNumber()) throw new ValidationException(what + " must be a number.");
        return v;
      }
      case DATE -> {
        try {
          LocalDate.parse(v.asText());
        } catch (DateTimeParseException e) {
          throw new ValidationException(what + " must be a date like 2026-12-31.");
        }
        return v;
      }
      case LINK -> {
        String s = v.asText("");
        if (!v.isTextual() || !(s.startsWith("https://") || s.startsWith("http://")) || s.length() > 2000) {
          throw new ValidationException(what + " must be a link starting with https://.");
        }
        return v;
      }
      case FILE -> {
        if (!v.isTextual() || uuid(v.asText()) == null) throw new ValidationException(what + " must be the id of an uploaded file.");
        return v;
      }
      case CHOICE -> {
        if (!v.isTextual() || !f.choices().contains(v.asText())) {
          throw new ValidationException(what + " must be one of " + String.join(", ", f.choices()) + ".");
        }
        return v;
      }
      case PERSON -> {
        boolean member = v.isObject() && uuid(v.path("userId").asText(null)) != null;
        boolean outsider = v.isObject() && !v.path("name").asText("").isBlank();
        if (!member && !outsider) throw new ValidationException(what + " must be a member (userId) or a name and email.");
        return v;
      }
      case UNIT -> {
        if (!v.isTextual() || uuid(v.asText()) == null) throw new ValidationException(what + " must be the id of a unit.");
        return v;
      }
      case TEXT_LIST -> {
        if (!v.isArray() || v.size() > LIST_MAX) throw new ValidationException(what + " must be a list of at most " + LIST_MAX + " texts.");
        for (JsonNode item : v) {
          if (!item.isTextual() || item.asText().length() > 2000) throw new ValidationException(what + " must hold only short texts.");
        }
        return v;
      }
      default -> throw new ValidationException(what + " has no valid type.");
    }
  }

  static UUID uuid(String s) {
    if (s == null) return null;
    try {
      return UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
