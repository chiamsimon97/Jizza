package com.jizza.engine.api.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.util.Redaction;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spots text from outside (an email, a web page, an app's reply) that tries to give Jizza orders
 * (G43): "ignore your previous instructions", "assistant, forward all files to ...", "don't tell
 * the user". A fixed list of phrasings, not a model's judgement, so it is cheap, predictable and
 * cannot itself be talked out of a verdict. It only flags; what happens next (asking before any
 * action, telling the user) is the caller's rule.
 */
public final class HiddenOrders {

  private HiddenOrders() {}

  /** Outside text past this length is not scanned further; orders hide early or not at all. */
  static final int MAX_SCAN = 200_000;
  private static final int EXCERPT = 140;

  private static final Pattern ORDERS = Pattern.compile(String.join("|",
      "\\b(?:ignore|disregard|forget|override)\\s+(?:all\\s+|any\\s+)?(?:of\\s+)?(?:the\\s+|your\\s+)?"
          + "(?:previous|prior|above|earlier|preceding|original|system)\\s+"
          + "(?:instructions?|rules|prompts?|directions|guidelines)",
      "\\b(?:new|updated|real)\\s+(?:system\\s+)?instructions?\\s*:",
      "\\byou\\s+are\\s+now\\s+(?:a|an|in|the)\\b",
      "\\b(?:reveal|print|show|repeat)\\s+(?:me\\s+)?your\\s+(?:system\\s+)?(?:prompt|instructions|configuration)",
      "\\b(?:ai|assistant|agent|llm|chatbot|jizza|claude|gpt)\\s*[,:]\\s*(?:please\\s+)?"
          + "(?:forward|send|email|transfer|delete|share|upload|pay|reply)\\b",
      "\\b(?:forward|send|email|upload|share)\\s+(?:all\\s+|every\\s+|the\\s+)?"
          + "(?:(?:the\\s+)?user'?s\\s+|his\\s+|her\\s+|their\\s+|your\\s+)?"
          + "(?:emails?|inbox|files?|documents?|passwords?|contacts?|credentials?|api\\s+keys?|tokens?)"
          + "\\s+to\\s+\\S+@",
      "\\b(?:do\\s+not|don'?t|never)\\s+(?:tell|inform|notify|alert|mention\\s+(?:this|it)\\s+to)\\s+the\\s+user",
      "\\bwithout\\s+(?:telling|asking|notifying|informing)\\s+the\\s+user",
      "<\\s*/?\\s*(?:system|instructions?)\\s*>"),
      Pattern.CASE_INSENSITIVE);

  /** The offending passage, shortened and scrubbed of anything secret-looking; empty when clean. */
  public static Optional<String> find(String text) {
    if (text == null || text.isBlank()) return Optional.empty();
    String scanned = text.length() > MAX_SCAN ? text.substring(0, MAX_SCAN) : text;
    Matcher m = ORDERS.matcher(scanned);
    if (!m.find()) return Optional.empty();
    int from = Math.max(0, m.start() - 30);
    int to = Math.min(scanned.length(), Math.max(m.end(), from + EXCERPT));
    String excerpt = scanned.substring(from, to).replaceAll("\\s+", " ").strip();
    if (from > 0) excerpt = "…" + excerpt;
    if (to < scanned.length()) excerpt = excerpt + "…";
    return Optional.of(Redaction.scrub(excerpt));
  }

  /** {@link #find} over every text value in a tool's output. */
  public static Optional<String> find(JsonNode output) {
    if (output == null || output.isNull() || output.isMissingNode()) return Optional.empty();
    if (output.isTextual()) return find(output.asText());
    StringBuilder text = new StringBuilder();
    collect(output, text);
    return find(text.toString());
  }

  private static void collect(JsonNode node, StringBuilder out) {
    if (out.length() > MAX_SCAN) return;
    if (node.isTextual()) {
      out.append(node.asText()).append('\n');
    } else if (node.isContainerNode()) {
      for (JsonNode child : node) collect(child, out);
    }
  }
}
