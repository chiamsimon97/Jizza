package com.jizza.engine.api.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EgressDnsTest {

  /** A DNS server that answers one way first and another way after (DNS rebinding). */
  private static final class RebindingDns implements InetAddressResolver {
    private final List<InetAddress> answers;
    private int calls;

    RebindingDns(InetAddress... answers) { this.answers = List.of(answers); }

    @Override
    public Stream<InetAddress> lookupByName(String host, LookupPolicy policy) {
      return Stream.of(answers.get(Math.min(calls++, answers.size() - 1)));
    }

    @Override
    public String lookupByAddress(byte[] addr) { return "x"; }
  }

  private static InetAddress ip(String literal) throws Exception {
    return InetAddress.getByName(literal);
  }

  private static InetAddressResolver.LookupPolicy any() {
    return InetAddressResolver.LookupPolicy.of(InetAddressResolver.LookupPolicy.IPV4
        | InetAddressResolver.LookupPolicy.IPV6);
  }

  @AfterEach
  void forget() { EgressDns.clear(); }

  @Test
  void aCheckedHostCannotBeRepointedAtTheMetadataAddressWhenTheConnectionResolvesIt() throws Exception {
    var resolver = new EgressDnsResolverProvider.Guarded(
        new RebindingDns(ip("93.184.216.34"), ip("169.254.169.254")));

    // The check's lookup: public, so the host is remembered.
    assertThat(resolver.lookupByName("evil.example", any()).toList()).containsExactly(ip("93.184.216.34"));
    EgressDns.remember("evil.example", EgressDns.Rule.PUBLIC_ONLY);

    // The connection's lookup gets the rebinding answer, and is refused.
    assertThatThrownBy(() -> resolver.lookupByName("Evil.Example.", any()))
        .isInstanceOf(UnknownHostException.class)
        .hasMessageContaining("169.254.169.254");
  }

  @Test
  void aLocalAiServerMayStayLocalButNeverBecomeMetadata() throws Exception {
    EgressDns.remember("my-llm.lan", EgressDns.Rule.NOT_METADATA);
    var resolver = new EgressDnsResolverProvider.Guarded(
        new RebindingDns(ip("192.168.1.20"), ip("169.254.169.254")));

    assertThat(resolver.lookupByName("my-llm.lan", any()).toList()).containsExactly(ip("192.168.1.20"));
    assertThatThrownBy(() -> resolver.lookupByName("my-llm.lan", any()))
        .isInstanceOf(UnknownHostException.class);
  }

  @Test
  void namesThatWereNeverCheckedResolveAsBefore() throws Exception {
    var resolver = new EgressDnsResolverProvider.Guarded(new RebindingDns(ip("127.0.0.1")));
    assertThat(resolver.lookupByName("localhost", any()).toList()).containsExactly(ip("127.0.0.1"));
  }

  @Test
  void theStricterRuleWins() {
    EgressDns.remember("both.example", EgressDns.Rule.PUBLIC_ONLY);
    EgressDns.remember("both.example", EgressDns.Rule.NOT_METADATA);
    assertThat(EgressDns.ruleFor("both.example")).isEqualTo(EgressDns.Rule.PUBLIC_ONLY);
  }

  @Test
  void addressLiteralsAreNotRemembered() {
    EgressDns.remember("10.0.0.1", EgressDns.Rule.PUBLIC_ONLY);
    EgressDns.remember("[::1]", EgressDns.Rule.PUBLIC_ONLY);
    assertThat(EgressDns.ruleFor("10.0.0.1")).isNull();
    assertThat(EgressDns.ruleFor("[::1]")).isNull();
  }

  @Test
  void theResolverIsRegisteredWithTheJvm() throws Exception {
    assertThat(ServiceLoader.load(InetAddressResolverProvider.class).stream()
        .map(ServiceLoader.Provider::type)).contains(EgressDnsResolverProvider.class);
    InetAddress.getAllByName("localhost");
    assertThat(EgressDns.resolverActive()).isTrue();
  }
}
