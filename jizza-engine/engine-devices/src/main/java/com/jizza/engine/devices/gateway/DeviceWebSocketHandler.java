package com.jizza.engine.devices.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.device.DeviceAgentGateway;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.devices.broker.CommandBroker;
import com.jizza.engine.devices.config.DeviceProperties;
import com.jizza.engine.devices.protocol.Protocol;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * {@code /agent/v1/ws}: the protocol over a plain WebSocket, one JSON envelope per text frame.
 *
 * <p>A device signs in with its access token, either as {@code Authorization: Bearer} on the
 * handshake or in its first message, a {@code hello} whose body carries {@code token}. Until then
 * nothing else is accepted, and a socket that does not sign in within
 * {@code jizza.devices.socket-sign-in-timeout} (15 seconds) is closed, even if it never sends a
 * frame. A signed-in socket that goes quiet for {@code jizza.devices.socket-idle-timeout} (five
 * minutes, many missed heartbeats) is closed too, so silent sockets cannot pile up.
 */
@Component
public class DeviceWebSocketHandler extends TextWebSocketHandler {

  private static final Logger log = LoggerFactory.getLogger(DeviceWebSocketHandler.class);
  static final String CALLER = "jizza.device.caller";
  private static final String OPENED_AT = "openedAt";
  private static final String HEARD_AT = "heardAt";
  /** Close code for "sign in again" (application range). */
  static final CloseStatus UNAUTHORIZED = new CloseStatus(4401, "unauthorized");
  /** Close code for a signed-in socket that went quiet; the device simply reconnects. */
  static final CloseStatus IDLE = new CloseStatus(4408, "idle");

  private final DeviceAgentGateway gateway;
  private final CommandBroker broker;
  private final DeviceHub hub;
  private final DeviceProperties props;
  /** Every open socket on this node, so silent ones can be found and closed. */
  private final Map<String, WebSocketSession> open = new ConcurrentHashMap<>();

  public DeviceWebSocketHandler(DeviceAgentGateway gateway, CommandBroker broker, DeviceHub hub,
                                DeviceProperties props) {
    this.gateway = gateway;
    this.broker = broker;
    this.hub = hub;
    this.props = props;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    session.setTextMessageSizeLimit(props.getMaxMessageBytes());
    long now = System.currentTimeMillis();
    session.getAttributes().put(OPENED_AT, now);
    session.getAttributes().put(HEARD_AT, now);
    open.put(session.getId(), session);
    String header = session.getHandshakeHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      try {
        signIn(session, header.substring(7).trim());
      } catch (AuthException e) {
        closeQuietly(session, UNAUTHORIZED);
        return;
      }
    }
  }

  /**
   * Closes sockets on this node that never signed in within the sign-in timeout, and signed-in ones
   * that have sent nothing for the idle timeout. Runs every few seconds on each node.
   */
  @Scheduled(fixedDelayString = "${jizza.devices.socket-check-interval:PT5S}")
  public void closeSilentSockets() {
    closeSilentSockets(System.currentTimeMillis());
  }

  void closeSilentSockets(long now) {
    long signIn = props.getSocketSignInTimeout().toMillis();
    long idle = props.getSocketIdleTimeout().toMillis();
    for (WebSocketSession session : open.values()) {
      if (!session.isOpen()) {
        open.remove(session.getId());
        continue;
      }
      Map<String, Object> attrs = session.getAttributes();
      if (attrs.get(CALLER) == null) {
        if (now - (long) attrs.getOrDefault(OPENED_AT, 0L) > signIn) {
          closeQuietly(session, UNAUTHORIZED);
          open.remove(session.getId());
        }
      } else if (now - (long) attrs.getOrDefault(HEARD_AT, 0L) > idle) {
        closeQuietly(session, IDLE);
        open.remove(session.getId());
      }
    }
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
    session.getAttributes().put(HEARD_AT, System.currentTimeMillis());
    JsonNode envelope;
    try {
      envelope = Json.mapper().readTree(message.getPayload());
    } catch (IOException e) {
      send(session, Protocol.error(null, null, Protocol.Errors.BAD_MESSAGE, "Not JSON"));
      return;
    }
    DeviceAgentGateway.Caller caller = (DeviceAgentGateway.Caller) session.getAttributes().get(CALLER);
    if (caller == null) {
      boolean hello = Protocol.HELLO.equals(envelope.path("type").asText());
      String token = envelope.path("body").path("token").asText(null);
      long openedAt = (long) session.getAttributes().getOrDefault(OPENED_AT, 0L);
      if (!hello || token == null
          || System.currentTimeMillis() - openedAt > props.getSocketSignInTimeout().toMillis()) {
        send(session, Protocol.error(null, envelope.path("id").asText(null),
            Protocol.Errors.UNAUTHORIZED, "Sign in first: send hello with your access token"));
        closeQuietly(session, UNAUTHORIZED);
        return;
      }
      try {
        caller = signIn(session, token);
      } catch (AuthException e) {
        send(session, Protocol.error(null, envelope.path("id").asText(null),
            Protocol.Errors.UNAUTHORIZED, e.getMessage()));
        closeQuietly(session, UNAUTHORIZED);
        return;
      }
    }
    // The token is checked again on every message, so a revoked or expired device is cut off.
    try {
      gateway.authenticate((String) session.getAttributes().get("token"));
    } catch (AuthException e) {
      send(session, Protocol.error(caller.deviceId(), envelope.path("id").asText(null),
          Protocol.Errors.UNAUTHORIZED, e.getMessage()));
      closeQuietly(session, UNAUTHORIZED);
      return;
    }
    JsonNode reply = gateway.receive(caller, envelope);
    if (reply != null) send(session, reply);
    if (Protocol.HELLO.equals(envelope.path("type").asText())
        && (reply == null || !Protocol.ERROR.equals(reply.path("type").asText()))) {
      broker.sendPending(caller.deviceId());
      for (JsonNode queued : hub.drain(caller.deviceId())) send(session, queued);
    }
    if (Protocol.BYE.equals(envelope.path("type").asText())) {
      closeQuietly(session, CloseStatus.NORMAL);
    }
  }

  private DeviceAgentGateway.Caller signIn(WebSocketSession session, String token) {
    DeviceAgentGateway.Caller caller = gateway.authenticate(token);
    WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, 10_000,
        props.getMaxMessageBytes() * 4);
    session.getAttributes().put(CALLER, caller);
    session.getAttributes().put("token", token);
    session.getAttributes().put("safe", safe);
    hub.attach(caller.deviceId(), new DeviceHub.Channel() {
      @Override
      public boolean send(String text) {
        try {
          safe.sendMessage(new TextMessage(text));
          return true;
        } catch (IOException | IllegalStateException e) {
          return false;
        }
      }

      @Override
      public String id() {
        return session.getId();
      }

      @Override
      public void close(String reason) {
        closeQuietly(session, new CloseStatus(4000, reason.length() > 100 ? reason.substring(0, 100) : reason));
      }
    });
    session.getAttributes().put("channelDevice", caller.deviceId());
    return caller;
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    open.remove(session.getId());
    Object deviceId = session.getAttributes().get("channelDevice");
    if (deviceId instanceof UUID id) {
      // Only forget the channel if it is still this session's; a newer socket may have replaced it.
      hub.detachSession(id, session.getId());
    }
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    log.debug("Device socket error", exception);
  }

  private static void send(WebSocketSession session, JsonNode envelope) {
    WebSocketSession target = session.getAttributes().get("safe") instanceof WebSocketSession s
        ? s : session;
    try {
      if (target.isOpen()) target.sendMessage(new TextMessage(Json.write(envelope)));
    } catch (IOException | IllegalStateException e) {
      log.debug("Could not send to a device socket", e);
    }
  }

  private static void closeQuietly(WebSocketSession session, CloseStatus status) {
    try {
      if (session.isOpen()) session.close(status);
    } catch (IOException e) {
      log.debug("Could not close a device socket", e);
    }
  }
}
