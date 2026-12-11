package com.jizza.engine.mcp;

import com.jizza.engine.api.connector.EgressGuard;
import io.modelcontextprotocol.spec.McpSchema;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Opens sessions, first putting the address of a server added in the app through the egress guard:
 * https only, and never a private, loopback or metadata address, exactly as a connector's calls.
 * A configured server is the owner's own decision and may be local, so it is not checked. The
 * address is checked again before each request the session makes.
 */
public class GuardedMcpSessions implements McpSession.Factory {

  private final McpSession.Factory delegate;
  private final ObjectProvider<EgressGuard> egress;

  public GuardedMcpSessions(McpSession.Factory delegate, ObjectProvider<EgressGuard> egress) {
    this.delegate = delegate;
    this.egress = egress;
  }

  @Override
  public McpSession open(String name, McpProperties.Server server) {
    if (server.getId() != null) {
      // A server on a paired app is reached through that app's own commands and limits.
      if (server.getTransport() == McpProperties.Transport.DEVICE) return delegate.open(name, server);
      if (server.getTransport() != McpProperties.Transport.HTTP
          && server.getTransport() != McpProperties.Transport.SSE) {
        throw new IllegalStateException("A server added in the app can only be reached over HTTP");
      }
      EgressGuard guard = egress.getIfAvailable();
      if (guard == null) {
        throw new IllegalStateException("The egress guard is unavailable, so the server is not reached");
      }
      URI address = URI.create(server.getUrl());
      guard.check(address, null);
      return new Rechecked(delegate.open(name, server), guard, address);
    }
    return delegate.open(name, server);
  }

  /**
   * A session that puts the server's address through the guard again before every request, not
   * only when it opened: the SDK looks the name up again for later requests, and the answer may
   * have changed since.
   */
  static final class Rechecked implements McpSession {
    private final McpSession session;
    private final EgressGuard guard;
    private final URI address;

    Rechecked(McpSession session, EgressGuard guard, URI address) {
      this.session = session;
      this.guard = guard;
      this.address = address;
    }

    @Override
    public List<McpSchema.Tool> listTools() {
      guard.check(address, null);
      return session.listTools();
    }

    @Override
    public McpSchema.CallToolResult callTool(String name, Map<String, Object> arguments) {
      guard.check(address, null);
      return session.callTool(name, arguments);
    }

    @Override
    public McpSchema.Implementation serverInfo() { return session.serverInfo(); }

    @Override
    public void close() { session.close(); }
  }
}
