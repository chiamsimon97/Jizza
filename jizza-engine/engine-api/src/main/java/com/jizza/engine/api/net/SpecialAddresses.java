package com.jizza.engine.api.net;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Which addresses an outbound call on someone's behalf may reach. The lists follow IANA's
 * special-purpose address registries: anything that is not globally reachable (private networks,
 * carrier-grade NAT, benchmarking and documentation ranges, the IPv6 unique-local range and so on)
 * is not public, and the cloud instance-metadata addresses are never reachable at all.
 */
public final class SpecialAddresses {

  private SpecialAddresses() {}

  /**
   * True when the address is on the public internet. Addresses that hide an IPv4 address inside an
   * IPv6 one (IPv4-mapped, NAT64) are judged by the address inside.
   */
  public static boolean isPublic(InetAddress address) {
    if (address == null) return false;
    if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isMulticastAddress()
        || address.isLinkLocalAddress() || address.isSiteLocalAddress()) {
      return false;
    }
    if (isMetadata(address)) return false;
    byte[] b = address.getAddress();
    if (b.length == 4) return isPublicIpv4(b);
    Inet4Address embedded = embeddedIpv4(b);
    if (embedded != null) return isPublic(embedded);
    return isPublicIpv6(b);
  }

  /**
   * True for addresses no AI server or other user-chosen host may ever be: "this host", link-local,
   * multicast and the cloud instance-metadata addresses, whatever hides them.
   */
  public static boolean isNeverAllowed(InetAddress address) {
    if (address == null) return true;
    if (address.isAnyLocalAddress() || address.isMulticastAddress() || address.isLinkLocalAddress()
        || isMetadata(address)) {
      return true;
    }
    byte[] b = address.getAddress();
    if (b.length == 4) return (b[0] & 0xFF) == 0;
    Inet4Address embedded = embeddedIpv4(b);
    return embedded != null && isNeverAllowed(embedded);
  }

  /** The cloud instance-metadata services: AWS, GCP and Azure (169.254.169.254), Alibaba, Azure's WireServer, AWS over IPv6. */
  public static boolean isMetadata(InetAddress address) {
    String text = address.getHostAddress();
    int scope = text.indexOf('%');
    if (scope >= 0) text = text.substring(0, scope);
    return text.equals("169.254.169.254") || text.equals("100.100.100.200")
        || text.equals("168.63.129.16") || text.equalsIgnoreCase("fd00:ec2:0:0:0:0:0:254");
  }

  private static boolean isPublicIpv4(byte[] b) {
    int a = b[0] & 0xFF;
    int s = b[1] & 0xFF;
    int t = b[2] & 0xFF;
    if (a == 0 || a == 10 || a == 127 || a >= 224) return false;           // this network, private, loopback, multicast, reserved
    if (a == 100 && s >= 64 && s <= 127) return false;                      // 100.64.0.0/10 carrier-grade NAT
    if (a == 169 && s == 254) return false;                                 // link-local
    if (a == 172 && s >= 16 && s <= 31) return false;                       // private
    if (a == 192 && s == 168) return false;                                 // private
    if (a == 192 && s == 0 && t == 0) return false;                         // 192.0.0.0/24 protocol assignments
    if (a == 192 && s == 0 && t == 2) return false;                         // TEST-NET-1
    if (a == 192 && s == 88 && t == 99) return false;                       // 6to4 relay anycast
    if (a == 198 && (s == 18 || s == 19)) return false;                     // 198.18.0.0/15 benchmarking
    if (a == 198 && s == 51 && t == 100) return false;                      // TEST-NET-2
    if (a == 203 && s == 0 && t == 113) return false;                       // TEST-NET-3
    return true;
  }

  private static boolean isPublicIpv6(byte[] b) {
    int w0 = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
    int w1 = ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    if ((b[0] & 0xFE) == 0xFC) return false;                                // fc00::/7 unique local
    if ((w0 & 0xFFC0) == 0xFEC0) return false;                              // fec0::/10 old site-local
    if (w0 == 0x2002) return false;                                         // 2002::/16 6to4
    if (w0 == 0x2001 && w1 == 0x0000) return false;                         // 2001::/32 Teredo
    if (w0 == 0x2001 && w1 == 0x0002 && b[4] == 0 && b[5] == 0) return false; // 2001:2::/48 benchmarking
    if (w0 == 0x2001 && (w1 & 0xFFF0) == 0x0010) return false;              // 2001:10::/28 old ORCHID
    if (w0 == 0x2001 && w1 == 0x0DB8) return false;                         // documentation
    if ((w0 & 0xFFFF) == 0x3FFF && (w1 & 0xF000) == 0) return false;       // 3fff::/20 documentation
    if (w0 == 0x5F00) return false;                                         // SRv6 SIDs
    if (w0 == 0x0064 && w1 == 0xFF9B) return false;                         // 64:ff9b:1::/48 local NAT64 (the /96 is handled above)
    if (w0 == 0x0100 && w1 == 0 && allZero(b, 4, 8)) return false;          // 100::/64 discard-only
    if (allZero(b, 0, 12)) return false;                                    // ::/96 old IPv4-compatible, and ::, ::1
    return true;
  }

  /** The IPv4 address inside an IPv4-mapped (::ffff:a.b.c.d) or well-known NAT64 (64:ff9b::a.b.c.d) address. */
  private static Inet4Address embeddedIpv4(byte[] b) {
    if (b.length != 16) return null;
    boolean mapped = allZero(b, 0, 10) && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
    boolean nat64 = b[0] == 0 && (b[1] & 0xFF) == 0x64 && (b[2] & 0xFF) == 0xFF
        && (b[3] & 0xFF) == 0x9B && allZero(b, 4, 12);
    if (!mapped && !nat64) return null;
    try {
      return (Inet4Address) InetAddress.getByAddress(new byte[] {b[12], b[13], b[14], b[15]});
    } catch (UnknownHostException e) {
      return null;
    }
  }

  private static boolean allZero(byte[] b, int from, int to) {
    for (int i = from; i < to; i++) {
      if (b[i] != 0) return false;
    }
    return true;
  }
}
