package com.jizza.engine.blueprint.check;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Choose path condition may read (spec 5.2, review G-11): only {@code start.<key>},
 * {@code record.<key>} and {@code job.priority}, and no namespace functions. The expression runs in
 * the shared JEXL sandbox, which adds its own timeout; this is the second wall, checked when the
 * blueprint is saved so a bad condition is found at design time.
 */
public final class ConditionRules {

  private static final Pattern STRING = Pattern.compile("'(?:[^'\\\\]|\\\\.)*'|\"(?:[^\"\\\\]|\\\\.)*\"");
  private static final Pattern NAMESPACE_CALL = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*\\s*:\\s*[A-Za-z_][A-Za-z0-9_]*\\s*\\(");
  private static final Pattern CHAIN = Pattern.compile(
      "(?<![A-Za-z0-9_.])([A-Za-z_][A-Za-z0-9_]*)((?:\\.[A-Za-z_][A-Za-z0-9_]*)*)");
  private static final Set<String> WORDS = Set.of("true", "false", "null", "empty", "size", "and", "or", "not",
      "eq", "ne", "lt", "le", "gt", "ge", "div", "mod");

  private ConditionRules() {}

  /** One read of the job's data: where it reads from and which key. */
  public record Read(String root, String key) {}

  /** What is wrong with the condition's references, in words; empty when it reads only what it may. */
  public static List<String> violations(String condition) {
    List<String> out = new ArrayList<>();
    String code = STRING.matcher(condition).replaceAll("''");
    if (NAMESPACE_CALL.matcher(code).find()) {
      out.add("it calls a function with a prefix; conditions use only the plain comparison language");
    }
    Matcher m = CHAIN.matcher(code);
    while (m.find()) {
      String root = m.group(1);
      String rest = m.group(2);
      if (WORDS.contains(root)) continue;
      if (root.equals("start") || root.equals("record")) {
        if (rest.isEmpty()) out.add("'" + root + "' must be followed by a field key, as in " + root + ".key");
        continue;
      }
      if (root.equals("job")) {
        if (!rest.startsWith(".priority")) out.add("'job" + rest + "' is not readable; only job.priority is");
        continue;
      }
      out.add("it reads '" + root + rest + "', but a condition may read only start.<key>, record.<key> and job.priority");
    }
    return out;
  }

  /** The start and record fields the condition reads. */
  public static Set<Read> reads(String condition) {
    Set<Read> out = new LinkedHashSet<>();
    Matcher m = CHAIN.matcher(STRING.matcher(condition).replaceAll("''"));
    while (m.find()) {
      String root = m.group(1);
      if (!root.equals("start") && !root.equals("record")) continue;
      String rest = m.group(2);
      if (rest.isEmpty()) continue;
      String key = rest.substring(1);
      int dot = key.indexOf('.');
      out.add(new Read(root, dot < 0 ? key : key.substring(0, dot)));
    }
    return out;
  }
}
