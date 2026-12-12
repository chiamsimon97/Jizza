package com.jizza.engine.connectors.egress;

import com.jizza.engine.api.connector.EgressGuard;
import com.jizza.engine.api.error.EgressBlockedException;
import com.jizza.engine.api.net.EgressDns;
import com.jizza.engine.api.net.SpecialAddresses;
import com.jizza.engine.connectors.config.ConnectorProperties;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The SSRF and egress guard (R8). Every outbound call the platform makes on the user's behalf --
 * OAuth token exchanges as well as generated tool calls -- goes through here first.
 *
 * <p>Four rules, applied in order:
 * <ol>
 *   <li>the scheme must be https (plain http only where explicitly enabled for development);</li>
 *   <li>the host must resolve, and <em>every</em> address it resolves to must be publicly
 *       routable -- everything on IANA's special-purpose lists (loopback, link-local, private,
 *       unique-local, CGNAT, benchmarking, documentation, 6to4, Teredo and so on), multicast and the
 *       cloud metadata addresses are all refused (see {@link SpecialAddresses});</li>
 *   <li>where the connection declares a host, the target must be that host or a subdomain of it,
 *       so a tool cannot be pointed somewhere the user never connected;</li>
 *   <li>anything that cannot be resolved or parsed is refused rather than attempted.</li>
 * </ol>
 *
 * <p>DNS is resolved here and the result is what is checked. A host that passes is remembered by
 * {@link EgressDns}, whose resolver applies the same rule to the lookup the HTTP client makes when
 * it connects, which closes the "resolves to a public address, then to 169.254.169.254" rebinding
 * gap between the check and the connection.
 */
@Component
public class DefaultEgressGuard implements EgressGuard {

  private static final Logger log = LoggerFactory.getLogger(DefaultEgressGuard.class);

  /** Name lookup, replaceable in tests. */
  interface Lookup {
    InetAddress[] all(String host) throws UnknownHostException;
  }

  private final ConnectorProperties props;
  private final Lookup lookup;
  private final AtomicBoolean warned = new AtomicBoolean();

  @org.springframework.beans.factory.annotation.Autowired
  public DefaultEgressGuard(ConnectorProperties props) {
    this(props, InetAddress::getAllByName);
  }

  DefaultEgressGuard(ConnectorProperties props, Lookup lookup) {
    this.props = props;
    this.lookup = lookup;
  }

  @Override
  public void check(URI target, String declaredHost) {
    if (target == null || target.getHost() == null) {
      throw new EgressBlockedException("The request target is not an absolute URL with a host");
    }
    String host = target.getHost().toLowerCase(Locale.ROOT);
    String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(Locale.ROOT);

    if (!scheme.equals("https") && !(scheme.equals("http") && plainHttpAllowedFor(host))) {
      throw new EgressBlockedException(
          "Only https targets are permitted; refused " + scheme + "://" + host);
    }

    if (declaredHost != null && !declaredHost.isBlank()) {
      String declared = normaliseHost(declaredHost);
      if (!host.equals(declared) && !host.endsWith("." + declared)) {
        throw new EgressBlockedException("This connection is declared for " + declared
            + "; refused a request to " + host);
      }
    }

    if (isExempt(host)) return;

    InetAddress[] addresses;
    try {
      addresses = lookup.all(host);
    } catch (UnknownHostException e) {
      throw new EgressBlockedException("Refused " + host + ": the host does not resolve");
    }
    if (addresses.length == 0) {
      throw new EgressBlockedException("Refused " + host + ": the host resolves to no address");
    }
    for (InetAddress address : addresses) {
      if (!isPubliclyRoutable(address)) {
        throw new EgressBlockedException("Refused " + host + ": it resolves to the non-public "
            + "address " + address.getHostAddress());
      }
    }
    // From here on every lookup of this name must pass the same rule, so the connection that
    // follows cannot be pointed somewhere else by a second, different DNS answer.
    EgressDns.remember(host, EgressDns.Rule.PUBLIC_ONLY);
    if (!EgressDns.resolverActive() && warned.compareAndSet(false, true)) {
      log.warn("The egress DNS resolver is not active, so outbound hosts are checked when a request "
          + "starts but not again when it connects. Check that engine-api's META-INF/services entry "
          + "for java.net.spi.InetAddressResolverProvider is on the classpath.");
    }
  }

  private boolean plainHttpAllowedFor(String host) {
    return props.getEgress().isAllowPlainHttp() || isExempt(host);
  }

  private boolean isExempt(String host) {
    if (props.getEgress().isAllowPrivateNetworks()) return true;
    return props.getEgress().getAllowHosts().stream()
        .anyMatch(allowed -> allowed.equalsIgnoreCase(host));
  }

  boolean isPubliclyRoutable(InetAddress address) {
    return SpecialAddresses.isPublic(address);
  }

  private String normaliseHost(String hostOrUrl) {
    String value = hostOrUrl.trim().toLowerCase(Locale.ROOT);
    if (value.contains("://")) {
      try {
        String host = URI.create(value).getHost();
        if (host != null) return host;
      } catch (IllegalArgumentException ignored) {
        // Fall through and treat the configured value as a bare host.
      }
    }
    int slash = value.indexOf('/');
    if (slash > 0) value = value.substring(0, slash);
    int colon = value.indexOf(':');
    if (colon > 0) value = value.substring(0, colon);
    return value;
  }
}
