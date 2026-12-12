package com.jizza.engine.api.net;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import org.junit.jupiter.api.Test;

class SpecialAddressesTest {

  private static InetAddress ip(String literal) throws Exception {
    return InetAddress.getByName(literal);
  }

  @Test
  void ianaSpecialPurposeRangesAreNotPublic() throws Exception {
    for (String a : new String[] {"0.1.2.3", "10.1.1.1", "100.64.0.1", "100.127.255.254", "127.0.0.1",
        "169.254.169.254", "172.16.0.1", "172.31.255.1", "192.0.0.170", "192.0.2.1", "192.88.99.1",
        "192.168.1.1", "198.18.0.1", "198.19.0.1", "198.51.100.1", "203.0.113.1", "224.0.0.1",
        "240.0.0.1", "255.255.255.255", "168.63.129.16", "::", "::1", "::ffff:10.0.0.1", "fc00::1",
        "fd00:ec2::254", "fe80::1", "fec0::1", "ff02::1", "64:ff9b::7f00:1", "64:ff9b:1::1",
        "2002:a00:1::1", "2001::1", "2001:2::1", "2001:10::1", "2001:db8::1", "3fff::1", "5f00::1",
        "100::1", "::a00:1"}) {
      assertThat(SpecialAddresses.isPublic(ip(a))).as(a).isFalse();
    }
  }

  @Test
  void publicAddressesArePublic() throws Exception {
    for (String a : new String[] {"93.184.216.34", "1.1.1.1", "100.63.255.255", "100.128.0.1",
        "172.32.0.1", "198.20.0.1", "2606:4700::1111", "2a00:1450::1", "64:ff9b::5db8:d822"}) {
      assertThat(SpecialAddresses.isPublic(ip(a))).as(a).isTrue();
    }
  }

  @Test
  void localNetworksAreAllowedForALocalServerButMetadataAndLinkLocalNeverAre() throws Exception {
    for (String a : new String[] {"127.0.0.1", "192.168.1.20", "10.0.0.5", "::1", "fd12::5"}) {
      assertThat(SpecialAddresses.isNeverAllowed(ip(a))).as(a).isFalse();
    }
    for (String a : new String[] {"169.254.169.254", "169.254.1.1", "100.100.100.200", "168.63.129.16",
        "fd00:ec2::254", "fe80::1", "0.0.0.0", "::", "224.0.0.1", "::ffff:169.254.169.254",
        "64:ff9b::a9fe:a9fe"}) {
      assertThat(SpecialAddresses.isNeverAllowed(ip(a))).as(a).isTrue();
    }
  }
}
