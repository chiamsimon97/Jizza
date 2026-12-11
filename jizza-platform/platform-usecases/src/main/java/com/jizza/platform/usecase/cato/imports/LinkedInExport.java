package com.jizza.platform.usecase.cato.imports;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.finance.imports.Csv;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads LinkedIn's "Get a copy of your data" ZIP (spec 6.1): Profile, Positions, Education, Skills,
 * Certifications, Projects, Languages and Honors CSVs, and Connections only when the user asks.
 * Columns are found by name, so a reordered or extended file still reads. Birth date, address and
 * messages are never read.
 */
public final class LinkedInExport {

  static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
  /** All CSVs together, uncompressed, so a small "zip bomb" can't fill the memory of the server. */
  static final long MAX_TOTAL_BYTES = 50L * 1024 * 1024;
  static final int MAX_ENTRIES = 500;
  static final int MAX_ROWS = 2000;
  private static final Pattern URL = Pattern.compile("https?://[^\\s,\\]\\[]+");

  private LinkedInExport() {}

  public record Read(List<ImportRow> rows, List<String> notes) {}

  public static Read read(byte[] zip, boolean connections) {
    Map<String, byte[]> files = unzip(zip);
    if (files.isEmpty()) throw new ValidationException("That isn't a LinkedIn data export (a ZIP of CSV files).");
    List<ImportRow> rows = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    boolean any = false;

    for (Map<String, String> r : table(files.get("profile.csv"))) {
      any = true;
      ObjectNode v = Json.obj();
      put(v, "headline", r.get("headline"));
      put(v, "summary", r.get("summary"));
      put(v, "location", r.get("geo location"));
      ArrayNode links = Json.mapper().createArrayNode();
      Matcher m = URL.matcher(r.getOrDefault("websites", ""));
      while (m.find() && links.size() < 10) links.add(m.group());
      if (!links.isEmpty()) v.set("links", links);
      if (!v.isEmpty()) rows.add(new ImportRow(CatoTable.PROFILE, v));
      break;
    }
    List<String> languages = new ArrayList<>();
    for (Map<String, String> r : table(files.get("languages.csv"))) {
      any = true;
      if (blank(r.get("name"))) continue;
      languages.add(r.get("name").strip());
    }
    if (!languages.isEmpty()) {
      ObjectNode v = Json.obj();
      v.set("languages", Json.mapper().valueToTree(languages));
      rows.add(new ImportRow(CatoTable.PROFILE, v));
    }
    for (Map<String, String> r : table(files.get("positions.csv"))) {
      any = true;
      if (blank(r.get("company name")) || blank(r.get("title"))) continue;
      ObjectNode v = Json.obj().put("employer", r.get("company name").strip()).put("title", r.get("title").strip());
      put(v, "location", r.get("location"));
      month(v, "startMonth", r.get("started on"));
      month(v, "endMonth", r.get("finished on"));
      bullets(v, r.get("description"));
      rows.add(new ImportRow(CatoTable.POSITION, v));
    }
    for (Map<String, String> r : table(files.get("education.csv"))) {
      any = true;
      if (blank(r.get("school name"))) continue;
      ObjectNode v = Json.obj().put("institute", r.get("school name").strip());
      put(v, "degree", r.get("degree name"));
      year(v, "startYear", r.get("start date"));
      year(v, "endYear", r.get("end date"));
      rows.add(new ImportRow(CatoTable.EDUCATION, v));
    }
    for (Map<String, String> r : table(files.get("skills.csv"))) {
      any = true;
      if (!blank(r.get("name"))) rows.add(new ImportRow(CatoTable.SKILL, Json.obj().put("name", r.get("name").strip())));
    }
    for (Map<String, String> r : table(files.get("certifications.csv"))) {
      any = true;
      if (blank(r.get("name"))) continue;
      ObjectNode v = Json.obj().put("name", r.get("name").strip());
      put(v, "issuer", r.get("authority"));
      put(v, "url", r.get("url"));
      put(v, "credentialId", r.get("license number"));
      day(v, "issuedOn", r.get("started on"));
      day(v, "expiresOn", r.get("finished on"));
      rows.add(new ImportRow(CatoTable.CERTIFICATION, v));
    }
    for (Map<String, String> r : table(files.get("projects.csv"))) {
      any = true;
      if (blank(r.get("title"))) continue;
      ObjectNode v = Json.obj().put("name", r.get("title").strip());
      put(v, "description", r.get("description"));
      if (!blank(r.get("url"))) v.putArray("links").add(r.get("url").strip());
      month(v, "startMonth", r.get("started on"));
      month(v, "endMonth", r.get("finished on"));
      rows.add(new ImportRow(CatoTable.PROJECT, v));
    }
    for (Map<String, String> r : table(files.get("honors.csv"))) {
      any = true;
      if (blank(r.get("title"))) continue;
      ObjectNode v = Json.obj().put("title", r.get("title").strip());
      put(v, "detail", r.get("description"));
      day(v, "onDate", r.get("issued on"));
      rows.add(new ImportRow(CatoTable.ACHIEVEMENT, v));
    }
    List<Map<String, String>> people = table(files.get("connections.csv"));
    if (!people.isEmpty()) {
      any = true;
      if (!connections) {
        notes.add(people.size() + " connections were left out. Tick \"Include my connections\" to add them to People.");
      } else {
        for (Map<String, String> r : people) {
          String name = (r.getOrDefault("first name", "") + " " + r.getOrDefault("last name", "")).strip();
          if (name.isEmpty()) continue;
          ObjectNode v = Json.obj().put("name", name);
          put(v, "company", r.get("company"));
          put(v, "role", r.get("position"));
          put(v, "email", r.get("email address"));
          put(v, "linkedinUrl", r.get("url"));
          v.put("howMet", "LinkedIn connection");
          rows.add(new ImportRow(CatoTable.CONTACT, v));
        }
      }
    }
    if (!any) throw new ValidationException("No LinkedIn files were found in that ZIP. Upload the export as LinkedIn sent it.");
    if (rows.size() > MAX_ROWS) throw new ValidationException("That export has more than " + MAX_ROWS + " rows.");
    return new Read(rows, notes);
  }

  /** File name (lower case, no folder) to bytes, for the CSVs only. */
  static Map<String, byte[]> unzip(byte[] zip) {
    return unzip(zip, MAX_FILE_BYTES, MAX_TOTAL_BYTES, MAX_ENTRIES);
  }

  /** As {@link #unzip(byte[])}, with the limits given (tests use small ones). */
  static Map<String, byte[]> unzip(byte[] zip, int maxFileBytes, long maxTotalBytes, int maxEntries) {
    Map<String, byte[]> out = new HashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      ZipEntry e;
      int count = 0;
      long total = 0;
      while ((e = in.getNextEntry()) != null) {
        if (++count > maxEntries) throw new ValidationException("That ZIP holds too many files to be a LinkedIn export.");
        if (e.isDirectory()) continue;
        String name = e.getName().replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (!name.endsWith(".csv")) continue;
        byte[] bytes = in.readNBytes(maxFileBytes + 1);
        if (bytes.length > maxFileBytes) throw new ValidationException(name + " in the ZIP is too large.");
        total += bytes.length;
        if (total > maxTotalBytes) throw new ValidationException("That ZIP holds too much to import.");
        out.put(name, bytes);
      }
    } catch (IOException e) {
      throw new ValidationException("That file isn't a readable ZIP.");
    }
    return out;
  }

  /** Rows as column name (lower case) to value; the header is the first row that has a known column. */
  static List<Map<String, String>> table(byte[] csv) {
    List<Map<String, String>> out = new ArrayList<>();
    if (csv == null) return out;
    List<List<String>> rows = Csv.read(csv, MAX_ROWS + 50);
    int h = -1;
    for (int i = 0; i < Math.min(rows.size(), 10); i++) {
      List<String> r = rows.get(i);
      if (r.stream().anyMatch(c -> List.of("name", "title", "first name", "company name", "school name", "headline")
          .contains(c.strip().toLowerCase(Locale.ROOT)))) {
        h = i;
        break;
      }
    }
    if (h < 0) return out;
    List<String> header = rows.get(h).stream().map(c -> c.strip().toLowerCase(Locale.ROOT)).toList();
    for (int i = h + 1; i < rows.size(); i++) {
      List<String> r = rows.get(i);
      if (r.stream().allMatch(String::isBlank)) continue;
      Map<String, String> m = new HashMap<>();
      for (int c = 0; c < header.size() && c < r.size(); c++) m.put(header.get(c), r.get(c));
      out.add(m);
    }
    return out;
  }

  static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  static void put(ObjectNode v, String f, String s) {
    if (!blank(s)) v.put(f, s.strip());
  }

  /** "Dec 2024", "2024-12" or "2024" as a month (a year alone is its January). */
  static void month(ObjectNode v, String f, String s) {
    if (blank(s)) return;
    s = s.strip();
    if (s.matches("\\d{4}")) s = s + "-01";
    v.put(f, s);
  }

  static void day(ObjectNode v, String f, String s) {
    if (blank(s)) return;
    s = s.strip();
    if (s.matches("\\d{4}-\\d{2}-\\d{2}")) {
      v.put(f, s);
      return;
    }
    try {
      v.put(f, com.jizza.platform.usecase.cato.records.CatoField.month(f, s).atDay(1).toString());
    } catch (ValidationException notMonth) {
      // Not a date this reader knows: left out, and the review shows the row without it.
    }
  }

  static void year(ObjectNode v, String f, String s) {
    if (blank(s)) return;
    Matcher m = Pattern.compile("(\\d{4})").matcher(s);
    if (m.find()) v.put(f, Integer.parseInt(m.group(1)));
  }

  /** A description as bullet lines: its own lines, without bullet marks. */
  static void bullets(ObjectNode v, String s) {
    if (blank(s)) return;
    ArrayNode out = Json.mapper().createArrayNode();
    for (String line : s.split("\\r?\\n")) {
      String t = line.replaceFirst("^\\s*[-*•·▪◦–]\\s*", "").strip();
      if (t.isEmpty()) continue;
      if (t.length() > 200) t = t.substring(0, 200);
      if (out.size() < 30) out.add(t);
    }
    if (!out.isEmpty()) v.set("bullets", out);
  }
}
