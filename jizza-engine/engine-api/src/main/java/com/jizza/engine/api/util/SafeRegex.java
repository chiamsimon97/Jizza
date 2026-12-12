package com.jizza.engine.api.util;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Runs a regular expression that someone other than us wrote -- a workflow author, a form, a remote
 * MCP server's schema -- without letting it pin a thread. Java's own engine backtracks, so a pattern
 * such as {@code (a+)+$} against a long run of {@code a}s can take longer than the universe; and it
 * ignores interrupts, so a timeout around it does not stop it.
 *
 * <p>So the pattern runs on RE2/J, which matches in linear time. A pattern RE2/J cannot express
 * (back-references, look-arounds, possessive quantifiers) falls back to Java's engine reading the
 * text through a {@link CharSequence} that gives up once a short time budget is spent. The text is
 * cut to {@value #MAX_INPUT} characters and the pattern to {@value #MAX_PATTERN}.
 */
public final class SafeRegex {

  /** Longest text a pattern is run against; the rest is ignored. */
  public static final int MAX_INPUT = 10_000;

  /** Longest pattern accepted. */
  public static final int MAX_PATTERN = 1_000;

  /** How long the fallback engine may spend on one match. */
  static final long BUDGET_NANOS = 250_000_000L;

  /** Thrown when a pattern takes too long to match; the text is treated as not matching. */
  public static class TooSlowException extends RuntimeException {
    TooSlowException() {
      super("That pattern takes too long to check");
    }
  }

  private SafeRegex() {}

  /** True when the pattern matches somewhere in the text. */
  public static boolean find(String regex, String text) {
    return run(regex, text, false).isPresent();
  }

  /** True when the pattern matches the whole text. */
  public static boolean matches(String regex, String text) {
    return run(regex, text, true).isPresent();
  }

  /** The first match's first group, or the whole match when the pattern has no groups. */
  public static Optional<String> firstGroup(String regex, String text) {
    return run(regex, text, false);
  }

  /** Every match replaced, as {@link String#replaceAll} does ({@code $1} names a group). */
  public static String replaceAll(String text, String regex, String replacement) {
    return replace(text, regex, replacement, true);
  }

  /** The first match replaced, as {@link String#replaceFirst} does. */
  public static String replaceFirst(String text, String regex, String replacement) {
    return replace(text, regex, replacement, false);
  }

  /** The text split around matches, as {@link String#split(String)} does. */
  public static String[] split(String text, String regex) {
    validate(regex);
    com.google.re2j.Pattern linear = linear(regex);
    if (linear != null) {
      String[] parts = linear.split(text);
      // String.split drops trailing empty strings; RE2/J's split(text) does the same.
      return parts;
    }
    return Pattern.compile(regex).split(new Deadline(text, System.nanoTime() + BUDGET_NANOS));
  }

  private static String replace(String text, String regex, String replacement, boolean all) {
    validate(regex);
    com.google.re2j.Pattern linear = linear(regex);
    if (linear != null) {
      com.google.re2j.Matcher m = linear.matcher(text);
      return all ? m.replaceAll(replacement) : m.replaceFirst(replacement);
    }
    Matcher m = Pattern.compile(regex).matcher(new Deadline(text, System.nanoTime() + BUDGET_NANOS));
    return all ? m.replaceAll(replacement) : m.replaceFirst(replacement);
  }

  private static com.google.re2j.Pattern linear(String regex) {
    try {
      return com.google.re2j.Pattern.compile(regex);
    } catch (RuntimeException unsupported) {
      return null;
    }
  }

  /**
   * Checks a pattern is valid, as {@link Pattern#compile} would.
   *
   * @throws PatternSyntaxException when it is not, or is too long
   */
  public static void validate(String regex) {
    if (regex.length() > MAX_PATTERN) {
      throw new PatternSyntaxException("Patterns can be at most " + MAX_PATTERN + " characters",
          regex.substring(0, 40) + "…", -1);
    }
    Pattern.compile(regex);
  }

  private static Optional<String> run(String regex, String text, boolean whole) {
    validate(regex);
    String input = text.length() > MAX_INPUT ? text.substring(0, MAX_INPUT) : text;
    com.google.re2j.Pattern linear = null;
    try {
      linear = com.google.re2j.Pattern.compile(regex);
    } catch (RuntimeException unsupported) {
      // Something only Java's engine understands: run that one with a time budget instead.
    }
    if (linear != null) {
      com.google.re2j.Matcher m = linear.matcher(input);
      if (!(whole ? m.matches() : m.find())) return Optional.empty();
      return Optional.of(m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group());
    }
    Matcher m = Pattern.compile(regex).matcher(new Deadline(input, System.nanoTime() + BUDGET_NANOS));
    if (!(whole ? m.matches() : m.find())) return Optional.empty();
    return Optional.of(m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group());
  }

  /** Text that refuses to be read past its deadline, which is what stops a backtracking match. */
  private record Deadline(String text, long deadline) implements CharSequence {
    @Override public int length() { return text.length(); }

    @Override public char charAt(int index) {
      if (System.nanoTime() > deadline) throw new TooSlowException();
      return text.charAt(index);
    }

    @Override public CharSequence subSequence(int start, int end) {
      return new Deadline(text.substring(start, end), deadline);
    }

    @Override public String toString() { return text; }
  }
}
