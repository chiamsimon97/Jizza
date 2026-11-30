package com.jizza.engine.api.blueprint;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Who a stage is for (spec 2.8): a seat, a unit (optionally the units below it), the poster's
 * manager, the unit chosen in a job field, the person in a field, that person's manager, or a
 * routing table that picks a unit or seat from one field's value.
 *
 * @param field the job field read, for the field-based kinds and the routing table
 * @param rows an ordered list for a routing table: the last matching row wins
 * @param defaultRow a routing table's row for every other value; required
 * @param headOnly for a Notify step: tell the unit's head seat only
 */
public record Target(Kind kind, UUID seatId, UUID unitId, boolean includeBelow, String field,
                     List<Row> rows, Row defaultRow, boolean headOnly) {

  public enum Kind {
    SEAT, UNIT, POSTER_MANAGER, UNIT_IN_FIELD, PERSON_IN_FIELD, MANAGER_OF_PERSON_IN_FIELD, ROUTING_TABLE;

    public String json() { return name().toLowerCase(Locale.ROOT); }

    public static Kind of(String json) {
      try {
        return valueOf(json.toUpperCase(Locale.ROOT));
      } catch (RuntimeException e) {
        return null;
      }
    }
  }

  /** One row of a routing table: this value goes to that unit or that seat. */
  public record Row(String value, UUID unitId, UUID seatId) {
    public boolean toUnit() { return unitId != null; }
  }

  public Target {
    rows = rows == null ? List.of() : List.copyOf(rows);
  }

  /** Whether the target resolves to a unit (so the unit rules apply) rather than a seat. */
  public boolean unitBased() {
    return kind == Kind.UNIT || kind == Kind.UNIT_IN_FIELD;
  }
}
