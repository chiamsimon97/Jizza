package com.jizza.engine.notifications.channels;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** The few Telegram Bot API calls Jizza uses. A test swaps in its own. */
public interface TelegramClient {

  /** One button under a message: {@code data} comes back in a callback when tapped. */
  record Button(String text, String data) {}

  boolean configured();

  /** The bot's username, for the t.me link; null when it can't be reached. */
  String botName();

  /** Sends a message; returns Telegram's message id, or null when it failed. */
  String send(String chatId, String text, List<List<Button>> buttons);

  void answerCallback(String callbackId, String text);

  /** Updates after {@code offset} (long polling, used when no webhook is set). */
  List<JsonNode> updates(long offset);
}
