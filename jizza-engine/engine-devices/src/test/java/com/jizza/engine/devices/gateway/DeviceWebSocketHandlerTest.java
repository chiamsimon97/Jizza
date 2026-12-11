package com.jizza.engine.devices.gateway;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.device.DeviceAgentGateway;
import com.jizza.engine.devices.broker.CommandBroker;
import com.jizza.engine.devices.config.DeviceProperties;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** Silent device sockets are closed, so they cannot use up the server's connections (JZ-23). */
class DeviceWebSocketHandlerTest {

  private final DeviceProperties props = new DeviceProperties();
  private final DeviceAgentGateway gateway = mock(DeviceAgentGateway.class);
  private final DeviceWebSocketHandler handler = new DeviceWebSocketHandler(gateway,
      mock(CommandBroker.class), mock(DeviceHub.class), props);

  private static WebSocketSession socket() {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attrs = new ConcurrentHashMap<>();
    when(session.getAttributes()).thenReturn(attrs);
    when(session.getId()).thenReturn(UUID.randomUUID().toString());
    when(session.getHandshakeHeaders()).thenReturn(new HttpHeaders());
    when(session.isOpen()).thenReturn(true);
    return session;
  }

  @Test
  void aSocketThatNeverSignsInIsClosedAfterTheSignInTimeout() throws Exception {
    WebSocketSession session = socket();
    handler.afterConnectionEstablished(session);
    long now = System.currentTimeMillis();

    handler.closeSilentSockets(now + 10_000);
    verify(session, never()).close(any());

    handler.closeSilentSockets(now + 16_000);
    verify(session).close(DeviceWebSocketHandler.UNAUTHORIZED);
  }

  @Test
  void aSignedInDeviceThatKeepsSendingHeartbeatsStaysOpen() throws Exception {
    WebSocketSession session = socket();
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth("token");
    when(session.getHandshakeHeaders()).thenReturn(headers);
    when(gateway.authenticate("token")).thenReturn(new DeviceAgentGateway.Caller(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
    handler.afterConnectionEstablished(session);

    // The socket has been open a long time; its last heartbeat was ten minutes ago...
    session.getAttributes().put("heardAt",
        System.currentTimeMillis() - Duration.ofMinutes(10).toMillis());
    // ...and now it beats again, so it is not idle.
    handler.handleTextMessage(session, new TextMessage("{\"type\":\"heartbeat\",\"body\":{}}"));
    handler.closeSilentSockets(System.currentTimeMillis() + Duration.ofMinutes(1).toMillis());
    verify(session, never()).close(any());
  }

  @Test
  void aSignedInSocketThatGoesQuietIsClosedAfterTheIdleTimeout() throws Exception {
    WebSocketSession session = socket();
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth("token");
    when(session.getHandshakeHeaders()).thenReturn(headers);
    when(gateway.authenticate("token")).thenReturn(new DeviceAgentGateway.Caller(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
    handler.afterConnectionEstablished(session);

    handler.closeSilentSockets(System.currentTimeMillis() + Duration.ofMinutes(6).toMillis());
    verify(session).close(DeviceWebSocketHandler.IDLE);
  }

  @Test
  void aClosedSocketIsForgotten() throws Exception {
    WebSocketSession session = socket();
    handler.afterConnectionEstablished(session);
    handler.afterConnectionClosed(session, CloseStatus.NORMAL);

    handler.closeSilentSockets(System.currentTimeMillis() + 60_000);
    verify(session, never()).close(any());
  }
}
