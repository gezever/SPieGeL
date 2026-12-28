package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tells clients apart by their address, for the limits per client (feature 002, FR-6). */
final class ClientAddress {

  /** Some proxies report the port as well, which differs for every connection. */
  private static final Pattern WITH_PORT = Pattern.compile("([0-9.]+):[0-9]+|\\[(.+)](:[0-9]+)?");

  private static final Pattern IPV4 = Pattern.compile("([0-9]{1,3}\\.){3}[0-9]{1,3}");

  /** All that is no address. It could be of any length and differ for every request. */
  private static final String UNKNOWN = "unknown";

  private static final int NETWORK_BYTES = 8;

  private ClientAddress() {}

  /**
   * Returns the IPv4 address, or the {@code /64} network of an IPv6 address, because one client
   * usually has a whole network. It never looks up a name.
   *
   * @param address the address that Tomcat gives for a request
   */
  static String of(String address) {
    String host = withoutPort(address);
    if (IPV4.matcher(host).matches()) {
      return host;
    }
    try {
      // In brackets, Java takes it for an IPv6 address or refuses it. The zone does not matter
      InetAddress parsed = InetAddress.getByName("[" + host.split("%", 2)[0] + "]");
      byte[] bytes = parsed.getAddress();
      return bytes.length > NETWORK_BYTES
          ? HexFormat.of().formatHex(bytes, 0, NETWORK_BYTES) + "/64"
          : parsed.getHostAddress(); // an IPv4 address, written as IPv6
    } catch (UnknownHostException e) {
      return UNKNOWN;
    }
  }

  private static String withoutPort(String address) {
    Matcher matcher = WITH_PORT.matcher(address);
    if (!matcher.matches()) {
      return address;
    }
    return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
  }
}
