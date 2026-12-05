package com.jizza.platform.usecase.cato.jobs;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Plain rules for reading a job description against the record (spec 5.3, open Q7 answered as
 * list-only): its requirement lines, its words, and whether a term from the record appears in a
 * line. No model reads the description, and no score is made up: a line is backed when a term
 * from the user's own rows appears in it, and is listed as not backed otherwise.
 */
public final class JobText {

  private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-*•·▪◦–]|\\d{1,2}[.)])\\s+(.+)$");
  private static final Set<String> STOP = Set.of("and", "the", "for", "with", "you", "your", "our", "are", "will",
      "have", "has", "who", "that", "this", "from", "into", "able", "ability", "experience", "years", "year",
      "strong", "good", "work", "working", "team", "teams", "role", "can", "all", "any", "plus", "etc", "using",
      "knowledge", "understanding", "skills", "skill", "must", "should", "would", "such", "other", "more", "least");

  private JobText() {}

  /** The description's bullet lines (what the role asks for), at most 40, each cut to 300 characters. */
  public static List<String> requirements(String description) {
    List<String> out = new ArrayList<>();
    if (description == null) return out;
    for (String line : description.split("\\R")) {
      var m = BULLET.matcher(line);
      if (!m.matches()) continue;
      String item = m.group(1).strip();
      if (item.length() < 3) continue;
      out.add(item.length() > 300 ? item.substring(0, 300) : item);
      if (out.size() >= 40) break;
    }
    return out;
  }

  /** The description's meaningful words, lower case. */
  public static Set<String> words(String text) {
    Set<String> out = new LinkedHashSet<>();
    if (text == null) return out;
    for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}+#.]+")) {
      String t = w.replaceAll("^\\.+|\\.+$", "");
      if (t.length() >= 2 && !STOP.contains(t) && !t.chars().allMatch(Character::isDigit)) out.add(t);
    }
    return out;
  }

  /** How many of the description's words a piece of the record shares with it. */
  public static int relevance(Set<String> descriptionWords, String text) {
    if (descriptionWords.isEmpty() || text == null) return 0;
    int n = 0;
    for (String w : words(text)) if (descriptionWords.contains(w)) n++;
    return n;
  }

  /** Whether a term (a skill or a title, possibly several words) appears in a line as whole words. */
  public static boolean mentions(String line, String term) {
    if (line == null || term == null || term.isBlank()) return false;
    String t = Pattern.quote(term.strip().toLowerCase(Locale.ROOT));
    return Pattern.compile("(?<![\\p{L}\\p{N}])" + t + "(?![\\p{L}\\p{N}+#])").matcher(line.toLowerCase(Locale.ROOT)).find();
  }
}
