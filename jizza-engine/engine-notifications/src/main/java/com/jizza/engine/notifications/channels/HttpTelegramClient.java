package com.jizza.engine.notifications.channels;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The Telegram Bot API over HTTPS, with the bot token from JIZZA_TELEGRAM_BOT_TOKEN. */
@Component
public class HttpTelegramClient implements TelegramClient {

  private static final Logger log = LoggerFactory.getLogger(HttpTelegramClient.class);
  static final int MAX_TEXT = 4000;

  private final String token;
  private final String base;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private volatile String botName;

  public HttpTelegramClient(@Value("${jizza.channels.telegram.bot-token:}") String token,
                            @Value("${jizza.channels.telegram.api-base:https://api.telegram.org}") String base) {
    this.token = token == null ? "" : token.strip();
    this.base = base;
  }

  @Override
  public boolean configured() {
    return !token.isEmpty();
  }

  @Override
  public String botName() {
    if (!configured()) return null;
    if (botName == null) {
      JsonNode me = call("getMe", Json.obj());
      if (me != null) botName = me.path("result").path("username").asText(null);
    }
    return botName;
  }

  @Override
  public String send(String chatId, String text, List<List<Button>> buttons) {
    String body = text == null ? "" : text;
    if (body.length() > MAX_TEXT) body = body.substring(0, MAX_TEXT - 1) + "…";
    ObjectNode req = Json.obj().put("chat_id", chatId).put("text", body)
        .put("disable_web_page_preview", true);
    if (buttons != null && !buttons.isEmpty()) {
      ArrayNode rows = req.putObject("reply_markup").putArray("inline_keyboard");
      for (List<Button> row : buttons) {
        ArrayNode r = rows.addArray();
        for (Button b : row) r.addObject().put("text", b.text()).put("callback_data", b.data());
      }
    }
    JsonNode res = call("sendMessage", req);
    return res == null ? null : res.path("result").path("message_id").asText(null);
  }

  @Override
  public void answerCallback(String callbackId, String text) {
    call("answerCallbackQuery", Json.obj().put("callback_query_id", callbackId)
        .put("text", text == null ? "" : text));
  }

  @Override
  public List<JsonNode> updates(long offset) {
    JsonNode res = call("getUpdates", Json.obj().put("offset", offset).put("timeout", 0)
        .putArray("allowed_updates").add("message").add("callback_query"));
    List<JsonNode> out = new ArrayList<>();
    if (res != null) res.path("result").forEach(out::add);
    return out;
  }

  private JsonNode call(String method, JsonNode body) {
    if (!configured()) return null;
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/bot" + token + "/" + method))
          .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.write(body))).build();
      HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
      JsonNode json = Json.read(res.body());
      if (!json.path("ok").asBoolean(false)) {
        log.warn("Telegram {} was refused: {}", method, json.path("description").asText(""));
        return null;
      }
      return json;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } catch (Exception e) {
      // Never log the URL: it holds the bot token.
      log.warn("Telegram {} failed: {}", method, e.getClass().getSimpleName());
      return null;
    }
  }
}
