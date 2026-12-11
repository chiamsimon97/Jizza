package com.jizza.engine.connectors.oauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Ties an OAuth callback to the browser that started the handshake.
 *
 * <p>The provider's authorization link carries the state in plain sight, so anyone given that link
 * could finish the handshake and attach their own account to the starter's connection. When the
 * handshake starts, the starter's browser also gets the state in an HttpOnly cookie; the callback
 * only completes when the browser it lands in presents the same state.
 */
public final class OAuthBrowserBinding {

  public static final String MISMATCH = "Finish connecting in the browser where you started it. "
      + "Start the connection again.";

  private OAuthBrowserBinding() {}

  /** True when the browser's cookie holds exactly the state the provider sent back. */
  public static boolean matches(String state, String browserState) {
    if (state == null || browserState == null || browserState.isBlank()) return false;
    return MessageDigest.isEqual(state.getBytes(StandardCharsets.UTF_8),
        browserState.getBytes(StandardCharsets.UTF_8));
  }
}
