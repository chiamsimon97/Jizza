package com.jizza.engine.workflow.sandbox;

import com.jizza.engine.api.error.SandboxViolationException;
import com.jizza.engine.api.util.SafeRegex;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Stand-ins for Java's own regex and repeat methods on text, which are closed to formulas and
 * scripts (JZ-24): a backtracking match ignores the timeout, and repeat() builds any size in one
 * step. {@link FormulaRewriter} turns a chained call such as {@code p.replaceAll('[^0-9]', '')}
 * into {@code re:replaceAll(p, '[^0-9]', '')}, so scripts written with them keep working, matching
 * on a linear-time engine and within the size a formula may build. These are not formula
 * functions the editor offers; they only keep older scripts running.
 */
public final class SafeText {

  /** The chained method names rewritten to this class. */
  public static final Set<String> METHODS = Set.of("replaceAll", "replaceFirst", "matches", "repeat");

  private SafeText() {}

  public static String replaceAll(Object s, Object regex, Object with) {
    return capped(() -> SafeRegex.replaceAll(text(s), text(regex), text(with)), regex);
  }

  public static String replaceFirst(Object s, Object regex, Object with) {
    return capped(() -> SafeRegex.replaceFirst(text(s), text(regex), text(with)), regex);
  }

  public static boolean matches(Object s, Object regex) {
    try {
      return SafeRegex.matches(text(regex), text(s));
    } catch (SafeRegex.TooSlowException e) {
      throw slow(regex);
    }
  }

  public static String repeat(Object s, Number times) {
    String t = text(s);
    long n = times == null ? 0 : times.longValue();
    if (n < 0) throw new SandboxViolationException("repeat needs a count of 0 or more");
    if ((long) t.length() * n > SandboxArithmetic.MAX_TEXT) throw SandboxArithmetic.tooLong();
    return t.repeat((int) n);
  }

  private static String capped(Supplier<String> work, Object regex) {
    String out;
    try {
      out = work.get();
    } catch (SafeRegex.TooSlowException e) {
      throw slow(regex);
    } catch (IllegalArgumentException e) {
      throw new SandboxViolationException("The pattern '" + text(regex) + "' is not valid");
    }
    if (out.length() > SandboxArithmetic.MAX_TEXT) throw SandboxArithmetic.tooLong();
    return out;
  }

  private static SandboxViolationException slow(Object regex) {
    return new SandboxViolationException("The pattern '" + text(regex) + "' takes too long to check");
  }

  private static String text(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
