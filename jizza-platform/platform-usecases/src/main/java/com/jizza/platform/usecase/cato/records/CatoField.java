package com.jizza.platform.usecase.cato.records;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One field of a Cato form: its type and limits, and how a value the user (or a chat fact) gave is
 * checked and stored. A value that does not pass is refused with a plain sentence naming the field.
 */
public record CatoField(String name, String label, Type type, boolean required, int max, List<String> values) {

  public enum Type {
    /** Text up to {@code max} characters. */
    TEXT,
    /** One of {@code values}. */
    ENUM,
    /** yyyy-mm-dd. */
    DATE,
    /** A month: yyyy-mm (stored as its first day); a full date is cut to its month. */
    MONTH,
    /** A whole number from 0 to {@code max}. */
    INT,
    /** An amount in rupees, 0 or more, at most two decimals. */
    MONEY,
    BOOL,
    /** An http(s) address. */
    URL,
    /** Up to {@code max} short lines of text, kept as a JSON list (skills used, bullets, languages). */
    LIST,
    /** The id of one of the owner's own rows. */
    REF,
    /** A date and time: yyyy-mm-ddThh:mm in India time, or with an offset; kept as UTC. */
    DATETIME
  }

  private static final Pattern MONTH = Pattern.compile("^(\\d{4})-(\\d{2})(-\\d{2})?$");

  public static CatoField text(String name, String label, int max) {
    return new CatoField(name, label, Type.TEXT, false, max, List.of());
  }

  public static CatoField oneOf(String name, String label, String... values) {
    return new CatoField(name, label, Type.ENUM, false, 0, List.of(values));
  }

  public static CatoField of(String name, String label, Type type) {
    return new CatoField(name, label, type, false, type == Type.INT ? 1_000_000 : 0, List.of());
  }

  public static CatoField list(String name, String label, int max) {
    return new CatoField(name, label, Type.LIST, false, max, List.of());
  }

  public static CatoField integer(String name, String label, int max) {
    return new CatoField(name, label, Type.INT, false, max, List.of());
  }

  public CatoField need() {
    return new CatoField(name, label, type, true, max, values);
  }

  /** A short hint of the format, for the model and the form. */
  public String hint() {
    return switch (type) {
      case ENUM -> "one of " + String.join(", ", values);
      case DATE -> "YYYY-MM-DD";
      case MONTH -> "YYYY-MM";
      case INT -> "whole number";
      case MONEY -> "amount in rupees, a plain number (24 LPA = 2400000)";
      case BOOL -> "true or false";
      case URL -> "web address";
      case LIST -> "list of short texts";
      case REF -> "id";
      case DATETIME -> "YYYY-MM-DDTHH:MM, India time";
      default -> "text";
    };
  }

  /**
   * The value as stored, or a JSON null to clear it.
   *
   * @throws ValidationException when it does not fit
   */
  public JsonNode clean(JsonNode v) {
    JsonNodeFactory f = JsonNodeFactory.instance;
    if (v == null || v.isNull() || v.isMissingNode() || (v.isTextual() && v.asText().isBlank())) {
      if (required) throw new ValidationException(label + " is needed.");
      return f.nullNode();
    }
    switch (type) {
      case TEXT -> {
        String s = v.isValueNode() ? v.asText().strip() : null;
        if (s == null) throw new ValidationException(label + " must be text.");
        if (s.length() > max) throw new ValidationException(label + " can be at most " + max + " characters.");
        return f.textNode(s);
      }
      case ENUM -> {
        String s = v.asText().strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (!values.contains(s)) throw new ValidationException(label + " must be one of " + String.join(", ", values) + ".");
        return f.textNode(s);
      }
      case DATE -> {
        try {
          return f.textNode(LocalDate.parse(v.asText().strip()).toString());
        } catch (DateTimeParseException e) {
          throw new ValidationException(label + " must be a date (YYYY-MM-DD).");
        }
      }
      case MONTH -> {
        return f.textNode(month(label, v.asText()).atDay(1).toString());
      }
      case INT -> {
        if (!v.canConvertToInt() && !(v.isTextual() && v.asText().strip().matches("\\d{1,9}"))) {
          throw new ValidationException(label + " must be a whole number.");
        }
        int n = v.isTextual() ? Integer.parseInt(v.asText().strip()) : v.asInt();
        if (n < 0 || n > max) throw new ValidationException(label + " must be between 0 and " + max + ".");
        return f.numberNode(n);
      }
      case MONEY -> {
        BigDecimal d;
        try {
          d = v.isNumber() ? v.decimalValue() : new BigDecimal(v.asText().strip().replace(",", ""));
        } catch (NumberFormatException e) {
          throw new ValidationException(label + " must be an amount.");
        }
        if (d.signum() < 0) throw new ValidationException(label + " can't be negative.");
        if (d.scale() > 2) throw new ValidationException(label + " can have at most two decimals.");
        if (d.compareTo(new BigDecimal("1000000000000")) >= 0) throw new ValidationException(label + " is too large.");
        return f.numberNode(d);
      }
      case BOOL -> {
        if (v.isBoolean()) return v;
        String s = v.asText().strip().toLowerCase(Locale.ROOT);
        if (List.of("true", "yes").contains(s)) return f.booleanNode(true);
        if (List.of("false", "no").contains(s)) return f.booleanNode(false);
        throw new ValidationException(label + " must be yes or no.");
      }
      case URL -> {
        String s = v.asText().strip();
        if (!s.matches("(?i)^https?://[^\\s]{3,}$")) {
          if (s.matches("(?i)^[a-z0-9.-]+\\.[a-z]{2,}(/\\S*)?$")) s = "https://" + s;
          else throw new ValidationException(label + " must be a web address.");
        }
        if (s.length() > 500) throw new ValidationException(label + " is too long.");
        return f.textNode(s);
      }
      case LIST -> {
        Set<String> out = new LinkedHashSet<>();
        if (v.isArray()) {
          for (JsonNode n : v) addLine(out, n.isObject() ? n.path("text").asText("") : n.asText(""));
        } else {
          for (String part : v.asText().split("[,\\n]")) addLine(out, part);
        }
        if (out.size() > max) throw new ValidationException(label + " can hold at most " + max + " entries.");
        ArrayNode arr = Json.mapper().createArrayNode();
        out.forEach(arr::add);
        return arr;
      }
      case REF -> {
        try {
          return f.textNode(java.util.UUID.fromString(v.asText().strip()).toString());
        } catch (IllegalArgumentException e) {
          throw new ValidationException(label + " must be an id.");
        }
      }
      case DATETIME -> {
        return f.textNode(instant(label, v.asText().strip()));
      }
      default -> throw new IllegalStateException(type.name());
    }
  }

  private static final java.time.format.DateTimeFormatter UTC_TEXT =
      java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'+00:00'");

  /** A date-time as Postgres prints a timestamptz in JSON, so a stored value compares equal. */
  public static String instant(String label, String s) {
    java.time.Instant at;
    try {
      at = java.time.OffsetDateTime.parse(s).toInstant();
    } catch (DateTimeParseException notOffset) {
      try {
        at = java.time.LocalDateTime.parse(s).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant();
      } catch (DateTimeParseException e) {
        throw new ValidationException(label + " must be a date and time (YYYY-MM-DDTHH:MM).");
      }
    }
    return UTC_TEXT.format(at.atOffset(java.time.ZoneOffset.UTC));
  }

  private static void addLine(Set<String> out, String raw) {
    String s = raw == null ? "" : raw.strip();
    if (s.isEmpty()) return;
    if (s.length() > 200) throw new ValidationException("A list entry can be at most 200 characters.");
    out.add(s);
  }

  /** "2026-12", "2026-12-01" or "Dec 2026" as a month. */
  public static YearMonth month(String label, String raw) {
    String s = raw == null ? "" : raw.strip();
    var m = MONTH.matcher(s);
    if (m.matches()) {
      try {
        return YearMonth.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
      } catch (java.time.DateTimeException e) {
        throw new ValidationException(label + " must be a month (YYYY-MM).");
      }
    }
    try {
      return YearMonth.parse(s, java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH));
    } catch (DateTimeParseException e) {
      throw new ValidationException(label + " must be a month (YYYY-MM).");
    }
  }
}
