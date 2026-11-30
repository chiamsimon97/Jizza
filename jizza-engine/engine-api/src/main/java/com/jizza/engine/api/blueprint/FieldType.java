package com.jizza.engine.api.blueprint;

import java.util.Locale;

/** What a field of a start form or contract holds (spec 2.7). */
public enum FieldType {
  TEXT, LONG_TEXT, NUMBER, MONEY, DATE, LINK, FILE, CHOICE, PERSON, UNIT, TEXT_LIST;

  public String json() { return name().toLowerCase(Locale.ROOT); }

  public static FieldType of(String json) {
    try {
      return valueOf(json.toUpperCase(Locale.ROOT));
    } catch (RuntimeException e) {
      return null;
    }
  }

  public boolean numeric() { return this == NUMBER || this == MONEY; }
}
