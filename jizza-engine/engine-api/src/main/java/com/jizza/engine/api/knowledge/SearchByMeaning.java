package com.jizza.engine.api.knowledge;

/**
 * Whether memory and notes are searched by meaning (a real embedding model) or only by shared
 * words (the offline hashing fallback). Settings > AI models shows it, so a person can tell why
 * "launch budget" did or didn't find "spend for the product release".
 */
public interface SearchByMeaning {

  /**
   * @param byMeaning true when a semantic embedding model indexes memory and notes
   * @param model     the model in use, e.g. "nomic-embed-text", or "word matching"
   * @param note      one plain sentence on why, or how to turn it on
   */
  record Status(boolean byMeaning, String model, String note) {}

  Status status();
}
