package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.error.ValidationException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Importing people from a file (spec 5.12, review C-16): the parser for the CSV and the matcher that turns
 * its rows into what would be created, filled or left alone. Both are plain code with no store, so a
 * preview and an apply decide exactly alike, and a second import of the same file finds everything in
 * place and changes nothing. An import never sends an invitation: it only fills a seat's planned holder.
 *
 * <p>The columns: {@code unit_path, unit_kind, seat_title, position, reports_to_email, holder_name,
 * holder_email}. Only the first, third and fourth are required. A unit path runs from just below the
 * company, with {@code /} or {@code >} between names; the company's own name may be written first.
 */
public final class OrgImportPlanner {

  private OrgImportPlanner() {}

  static final List<String> COLUMNS = List.of("unit_path", "unit_kind", "seat_title", "position",
      "reports_to_email", "holder_name", "holder_email");
  private static final List<String> REQUIRED = List.of("unit_path", "seat_title", "position");
  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
  private static final int MAX_NAME = 100;

  public record Row(int line, List<String> unitPath, String unitKind, String seatTitle, String position,
                    String reportsToEmail, String holderName, String holderEmail) {}

  public record RowError(int line, String column, String message) {}

  public record Parsed(List<Row> rows, List<RowError> errors) {}

  // ── Parsing ───────────────────────────────────────────────────────────────

  /** Reads the file. More than {@code maxRows} data rows is refused as a whole; a bad row is reported and skipped. */
  public static Parsed parse(String text, int maxRows) {
    if (text == null || text.isBlank()) throw new ValidationException("The file is empty.");
    if (text.charAt(0) == '\uFEFF') text = text.substring(1);
    List<List<String>> lines = records(text);
    if (lines.isEmpty()) throw new ValidationException("The file is empty.");
    List<String> header = lines.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT).replace(' ', '_')).toList();
    for (String need : REQUIRED) {
      if (!header.contains(need)) {
        throw new ValidationException("The first line must name the columns, and \"" + need + "\" is missing. Columns: "
            + String.join(", ", COLUMNS) + ".");
      }
    }
    List<Row> rows = new ArrayList<>();
    List<RowError> errors = new ArrayList<>();
    int data = 0;
    for (int i = 1; i < lines.size(); i++) {
      List<String> cells = lines.get(i);
      if (cells.stream().allMatch(c -> c.isBlank())) continue;
      if (++data > maxRows) {
        throw new ValidationException("A file can have up to " + maxRows + " rows; this one has more. Split it and import it in parts.");
      }
      int line = i + 1;
      Map<String, String> v = new HashMap<>();
      for (int c = 0; c < header.size() && c < cells.size(); c++) v.put(header.get(c), cells.get(c).trim());
      String problem = null;
      String column = null;
      List<String> path = path(v.getOrDefault("unit_path", ""));
      String title = v.getOrDefault("seat_title", "");
      String position = v.getOrDefault("position", "");
      String email = v.getOrDefault("holder_email", "").toLowerCase(Locale.ROOT);
      String reportsTo = v.getOrDefault("reports_to_email", "").toLowerCase(Locale.ROOT);
      String holderName = v.getOrDefault("holder_name", "");
      String kind = v.getOrDefault("unit_kind", "").toLowerCase(Locale.ROOT);
      if (path.isEmpty()) { problem = "Say which unit the seat is in."; column = "unit_path"; }
      else if (path.stream().anyMatch(s -> s.length() > MAX_NAME)) { problem = "A unit name is limited to " + MAX_NAME + " characters."; column = "unit_path"; }
      else if (title.isEmpty() || title.length() > MAX_NAME) { problem = "Give the seat a title of up to " + MAX_NAME + " characters."; column = "seat_title"; }
      else if (position.isEmpty()) { problem = "Name the position."; column = "position"; }
      else if (!kind.isEmpty() && !kindOk(kind)) { problem = "The unit kind is division, department, team, squad, function or guild."; column = "unit_kind"; }
      else if (!email.isEmpty() && (!EMAIL.matcher(email).matches() || email.length() > 320)) { problem = "That is not an email address."; column = "holder_email"; }
      else if (!reportsTo.isEmpty() && !EMAIL.matcher(reportsTo).matches()) { problem = "That is not an email address."; column = "reports_to_email"; }
      else if (holderName.length() > MAX_NAME) { problem = "A name is limited to " + MAX_NAME + " characters."; column = "holder_name"; }
      else if (!email.isEmpty() && holderName.isEmpty()) { problem = "Give the name this person goes by, next to the email."; column = "holder_name"; }
      if (problem != null) {
        errors.add(new RowError(line, column, problem));
        continue;
      }
      rows.add(new Row(line, path, kind, title, position, reportsTo, holderName, email));
    }
    return new Parsed(rows, errors);
  }

  private static boolean kindOk(String k) {
    return Set.of("division", "department", "team", "squad", "function", "guild").contains(k);
  }

  private static List<String> path(String raw) {
    List<String> out = new ArrayList<>();
    for (String part : raw.split("[/>]")) {
      String t = part.trim();
      if (!t.isEmpty()) out.add(t);
    }
    return out;
  }

  /** RFC 4180 records: quoted fields may hold commas, quotes ("") and line breaks. */
  static List<List<String>> records(String text) {
    List<List<String>> out = new ArrayList<>();
    List<String> row = new ArrayList<>();
    StringBuilder cell = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
          else quoted = false;
        } else cell.append(c);
      } else if (c == '"' && cell.length() == 0) {
        quoted = true;
      } else if (c == ',') {
        row.add(cell.toString());
        cell.setLength(0);
      } else if (c == '\n' || c == '\r') {
        if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
        row.add(cell.toString());
        cell.setLength(0);
        out.add(row);
        row = new ArrayList<>();
      } else cell.append(c);
    }
    if (quoted) throw new ValidationException("A quoted value is never closed.");
    if (cell.length() > 0 || !row.isEmpty()) {
      row.add(cell.toString());
      out.add(row);
    }
    return out;
  }

  // ── Matching ──────────────────────────────────────────────────────────────

  public record UnitRef(UUID id, UUID parentId, String name, boolean root) {}

  public record SeatRef(UUID id, UUID unitId, String title, boolean vacant, String plannedName, String plannedEmail,
                        String holderEmail) {}

  public record PositionRef(UUID id, String name) {}

  /** What the account has now. {@code seats} must be in the order the account lists them. */
  public record Snapshot(List<UnitRef> units, List<SeatRef> seats, List<PositionRef> positions) {}

  /** A unit to create, by the key of its path; its parent's key is {@code null} for a unit directly under the company. */
  public record NewUnit(String key, String parentKey, String name, String kind) {}

  public record NewSeat(int line, String unitKey, UUID positionId, String title, String holderName, String holderEmail,
                        String reportsToEmail) {}

  public record Fill(UUID seatId, String holderName, String holderEmail) {}

  public record Plan(List<NewUnit> units, List<NewSeat> seats, List<Fill> fills, int unchanged, List<RowError> errors,
                     List<RowError> notes) {}

  /** The key of a unit path, as the matcher compares it. */
  static String key(List<String> path) {
    return String.join("/", path.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
  }

  public static Plan plan(Parsed parsed, Snapshot now) {
    UnitRef root = now.units().stream().filter(UnitRef::root).findFirst().orElseThrow();
    Map<UUID, UnitRef> byId = new HashMap<>();
    for (UnitRef u : now.units()) byId.put(u.id(), u);
    Map<String, UUID> unitByKey = new HashMap<>();
    Map<UUID, String> keyOf = new HashMap<>();
    for (UnitRef u : now.units()) {
      if (u.root()) continue;
      List<String> names = new ArrayList<>();
      for (UnitRef x = u; x != null && !x.root(); x = byId.get(x.parentId())) names.add(0, x.name());
      unitByKey.putIfAbsent(key(names), u.id());
      keyOf.put(u.id(), key(names));
    }
    Map<String, UUID> positionByName = new HashMap<>();
    for (PositionRef p : now.positions()) positionByName.putIfAbsent(p.name().toLowerCase(Locale.ROOT), p.id());

    Map<String, List<SeatRef>> existing = new HashMap<>();
    Set<String> takenEmails = new HashSet<>();
    for (SeatRef s : now.seats()) {
      String k = keyOf.getOrDefault(s.unitId(), "") + "|" + s.title().toLowerCase(Locale.ROOT);
      existing.computeIfAbsent(k, x -> new ArrayList<>()).add(s);
      for (String e : new String[] {s.plannedEmail(), s.holderEmail()}) {
        if (e != null && !e.isBlank()) {
          takenEmails.add(e.toLowerCase(Locale.ROOT));
        }
      }
    }

    Map<String, NewUnit> toCreate = new LinkedHashMap<>();
    List<NewSeat> seats = new ArrayList<>();
    List<Fill> fills = new ArrayList<>();
    List<RowError> errors = new ArrayList<>(parsed.errors());
    List<RowError> notes = new ArrayList<>();
    Map<String, Integer> occurrence = new HashMap<>();
    Set<String> fileEmails = new HashSet<>();
    int unchanged = 0;

    for (Row r : parsed.rows()) {
      List<String> path = r.unitPath();
      if (path.get(0).equalsIgnoreCase(root.name()) && !unitByKey.containsKey(key(path))) path = path.subList(1, path.size());
      if (path.isEmpty()) {
        errors.add(new RowError(r.line(), "unit_path", "A seat goes in a unit below the company; name one."));
        continue;
      }
      UUID position = positionByName.get(r.position().toLowerCase(Locale.ROOT));
      if (position == null) {
        errors.add(new RowError(r.line(), "position", "There is no position called \"" + r.position() + "\". Add it first on the Positions page."));
        continue;
      }
      if (!r.holderEmail().isEmpty() && fileEmails.contains(r.holderEmail())) {
        errors.add(new RowError(r.line(), "holder_email", "This email is already planned for another seat in this file."));
        continue;
      }
      String unitKey = key(path);
      String seatKey = unitKey + "|" + r.seatTitle().toLowerCase(Locale.ROOT);
      int n = occurrence.merge(seatKey, 1, Integer::sum) - 1;
      List<SeatRef> have = unitByKey.containsKey(unitKey) ? existing.getOrDefault(seatKey, List.of()) : List.of();
      if (n < have.size()) {
        SeatRef seat = have.get(n);
        boolean nothingPlanned = seat.vacant() && blank(seat.plannedName()) && blank(seat.plannedEmail());
        if (!r.holderName().isEmpty() && nothingPlanned) {
          if (!r.holderEmail().isEmpty() && takenEmails.contains(r.holderEmail())) {
            errors.add(new RowError(r.line(), "holder_email", "This email is already planned for, or held by, another seat."));
            continue;
          }
          fills.add(new Fill(seat.id(), r.holderName(), r.holderEmail()));
          if (!r.holderEmail().isEmpty()) { fileEmails.add(r.holderEmail()); }
        } else {
          unchanged++;
          if (!r.holderEmail().isEmpty()) fileEmails.add(r.holderEmail());
        }
        continue;
      }
      if (!r.holderEmail().isEmpty() && takenEmails.contains(r.holderEmail())) {
        errors.add(new RowError(r.line(), "holder_email", "This email is already planned for, or held by, another seat."));
        continue;
      }
      for (int depth = 1; depth <= path.size(); depth++) {
        List<String> prefix = path.subList(0, depth);
        String k = key(prefix);
        if (unitByKey.containsKey(k) || toCreate.containsKey(k)) continue;
        String kind = depth == path.size() && !r.unitKind().isEmpty() ? r.unitKind() : "team";
        toCreate.put(k, new NewUnit(k, depth == 1 ? null : key(path.subList(0, depth - 1)), prefix.get(depth - 1), kind));
      }
      if (!r.holderEmail().isEmpty()) { fileEmails.add(r.holderEmail()); }
      seats.add(new NewSeat(r.line(), unitKey, position, r.seatTitle(), r.holderName(), r.holderEmail(), r.reportsToEmail()));
    }
    // A seat can report to a seat that exists, or to one planned earlier in the file; never to a later one.
    Set<String> placed = new HashSet<>(takenEmails);
    for (Fill f : fills) if (!f.holderEmail().isEmpty()) placed.add(f.holderEmail());
    for (NewSeat s : seats) {
      if (!s.reportsToEmail().isEmpty() && !placed.contains(s.reportsToEmail())) {
        notes.add(new RowError(s.line(), "reports_to_email", "No seat held or planned earlier has this email, so the seat reports to its unit's head."));
      }
      if (!s.holderEmail().isEmpty()) placed.add(s.holderEmail());
    }
    return new Plan(new ArrayList<>(toCreate.values()), seats, fills, unchanged, errors, notes);
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }
}
