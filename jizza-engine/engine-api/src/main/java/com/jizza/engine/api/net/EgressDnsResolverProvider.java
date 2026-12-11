package com.jizza.engine.api.net;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.List;
import java.util.stream.Stream;

/**
 * The JVM's name resolver: the system one, plus {@link EgressDns}'s rule for hosts that passed an
 * egress check. Registered in {@code META-INF/services}, so the JVM picks it up on its first lookup.
 * Every other name resolves exactly as before.
 */
public final class EgressDnsResolverProvider extends InetAddressResolverProvider {

  @Override
  public InetAddressResolver get(Configuration configuration) {
    InetAddressResolver system = configuration.builtinResolver();
    EgressDns.markResolverActive();
    return new Guarded(system);
  }

  @Override
  public String name() { return "jizza-egress-dns"; }

  static final class Guarded implements InetAddressResolver {
    private final InetAddressResolver system;

    Guarded(InetAddressResolver system) { this.system = system; }

    @Override
    public Stream<InetAddress> lookupByName(String host, LookupPolicy policy)
        throws UnknownHostException {
      Stream<InetAddress> answer = system.lookupByName(host, policy);
      if (EgressDns.ruleFor(host) == null) return answer;
      List<InetAddress> addresses = answer.toList();
      return EgressDns.filter(host, addresses).stream();
    }

    @Override
    public String lookupByAddress(byte[] addr) throws UnknownHostException {
      return system.lookupByAddress(addr);
    }
  }
}
