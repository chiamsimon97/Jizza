package com.jizza.engine.workflow.sandbox;

import com.jizza.engine.api.error.SandboxViolationException;
import com.jizza.engine.api.util.SafeRegex;
import java.math.MathContext;
import org.apache.commons.jexl3.JexlArithmetic;

/**
 * JEXL's arithmetic with two limits a shared formula pool needs (JZ-24):
 * <ul>
 *   <li>text built with {@code +} stops at {@value #MAX_TEXT} characters, so a script that doubles a
 *       string in a loop fails quickly instead of filling the heap before its timeout;</li>
 *   <li>the {@code =~} operator matches with {@link SafeRegex}, so a pathological pattern cannot
 *       pin a thread that the timeout's interrupt would not stop.</li>
 * </ul>
 */
final class SandboxArithmetic extends JexlArithmetic {

  /** The longest text a formula or script may build. */
  static final int MAX_TEXT = 1_000_000;

  SandboxArithmetic(boolean strict) {
    super(strict);
  }

  private SandboxArithmetic(boolean strict, MathContext context, int scale) {
    super(strict, context, scale);
  }

  @Override
  protected JexlArithmetic createWithOptions(boolean strict, MathContext context, int scale) {
    return new SandboxArithmetic(strict, context, scale);
  }

  @Override
  public Object add(Object left, Object right) {
    if (left instanceof CharSequence a && right != null
        && (long) a.length() + String.valueOf(right).length() > MAX_TEXT
        || right instanceof CharSequence b && left != null
        && (long) b.length() + String.valueOf(left).length() > MAX_TEXT) {
      throw tooLong();
    }
    return super.add(left, right);
  }

  @Override
  public Boolean contains(Object container, Object value) {
    if (value != null && container instanceof java.util.regex.Pattern pattern) {
      return safeMatch(pattern.pattern(), value.toString());
    }
    if (value != null && container instanceof CharSequence regex) {
      return safeMatch(regex.toString(), value.toString());
    }
    return super.contains(container, value);
  }

  private static boolean safeMatch(String regex, String text) {
    try {
      return SafeRegex.matches(regex, text);
    } catch (SafeRegex.TooSlowException e) {
      throw new SandboxViolationException("The pattern '" + regex + "' takes too long to check");
    }
  }

  static SandboxViolationException tooLong() {
    return new SandboxViolationException("That text would be longer than " + MAX_TEXT
        + " characters");
  }
}
