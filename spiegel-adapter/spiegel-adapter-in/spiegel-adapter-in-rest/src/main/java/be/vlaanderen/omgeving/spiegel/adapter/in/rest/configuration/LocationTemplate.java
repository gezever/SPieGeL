package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a redirect leads: a path on the tenant's public address, or an <code>http(s)</code> address
 * with a path, such as <code>https://{concept}.example.org/{id}</code>. It is filled in with values
 * that a client has sent, so it sees to it that a value stays in its place (feature 009, story 5).
 *
 * <p>The URI of a resource is a {@link UriTemplate} instead, because that has to be exactly what
 * was sent.
 */
public final class LocationTemplate {

  /** The placeholder for the URI of the resource, as one value. */
  public static final String RESOURCE = "resource";

  /** What follows the braces of {@link UriTemplate#BASE}, if the location is on the tenant. */
  private static final Pattern ON_TENANT = Pattern.compile("(?:\\{base})?/.*");

  private static final Pattern ADDRESS =
      Pattern.compile(
          "(?<scheme>https?)://(?<host>[^/?#@:\\[\\]]+|\\[[0-9A-Fa-f:.]+])(?::(?<port>[0-9]+))?(?=/)");

  private static final Pattern FIXED_HOST = Pattern.compile("[A-Za-z0-9._-]+|\\[.+]");

  /**
   * What has to follow the last variable in a host: two whole names at least, so that the domain is
   * one that the configuration chose. The last is not a number, which would make it an IP address.
   */
  private static final Pattern REST_OF_HOST =
      Pattern.compile("[A-Za-z0-9-]*(?:\\.[A-Za-z0-9-]+)+\\.[A-Za-z][A-Za-z0-9-]*");

  /** A value that is one name, or a part of one, in a host. */
  private static final Pattern NAME_IN_HOST =
      Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?");

  private static final Pattern ENCODED = Pattern.compile("%[0-9A-Fa-f]{2}");
  private static final String UNRESERVED = "-._~";

  private final UriTemplate template;

  /** The address in front of the path, or {@code null} if the location is on the tenant. */
  private final Address address;

  /** Where the query or the fragment starts, whichever comes first. */
  private final int pathEnd;

  private LocationTemplate(UriTemplate template, Address address) {
    this.template = template;
    this.address = address;
    String text = template.text();
    Matcher end = Pattern.compile("[?#]").matcher(text);
    pathEnd = end.find() ? end.start() : text.length();
  }

  /** The scheme, the host, which can have variables, and the port, or {@code -1}. */
  private record Address(String scheme, UriTemplate host, int port) {}

  /**
   * Reads a location.
   *
   * @throws IllegalArgumentException if it is not a path or an address with a path, or if a client
   *     could make it lead to any host
   */
  public static LocationTemplate of(UriTemplate template) {
    String text = template.text();
    if (ON_TENANT.matcher(text).matches()) {
      return new LocationTemplate(template, null);
    }
    if (!text.matches("https?://.*")) {
      throw new IllegalArgumentException(
          "the location '" + text + "' is neither a path nor an http(s) URL");
    }
    Matcher address = ADDRESS.matcher(text);
    if (!address.lookingAt()) {
      throw new IllegalArgumentException(
          "the location '" + text + "' does not start with a host, a port if need be, and a path");
    }
    UriTemplate host = new UriTemplate(address.group("host"));
    if (!FIXED_HOST.matcher(host.replace(name -> "x")).matches()) {
      throw new IllegalArgumentException(
          "the host '" + host.text() + "' in the location '" + text + "' is not a host name");
    }
    if (!host.variables().isEmpty()) {
      String rest = host.text().substring(host.text().lastIndexOf('}') + 1);
      if (host.variables().contains(UriTemplate.BASE) || !REST_OF_HOST.matcher(rest).matches()) {
        throw new IllegalArgumentException(
            "the host in the location '"
                + text
                + "' does not end in two fixed names at least, such as '.example.org'");
      }
    }
    return new LocationTemplate(
        template, new Address(address.group("scheme"), host, port(text, address.group("port"))));
  }

  private static int port(String location, String port) {
    if (port == null) {
      return -1;
    }
    if (port.length() > 5 || Integer.parseInt(port) > 65_535) {
      throw new IllegalArgumentException(
          "the port in the location '" + location + "' does not exist");
    }
    return Integer.parseInt(port);
  }

  /** The location as configured. */
  public String text() {
    return template.text();
  }

  /** The names of the placeholders in the host. */
  public Set<String> variablesInHost() {
    return address == null ? Set.of() : address.host().variables();
  }

  /**
   * Fills in a location for a client that is sent on, whatever it asked for. If that is within the
   * tenant, a value may have a segment {@code ..}, because it leads to SPieGeL again.
   *
   * @param base the public address of the tenant
   * @param variables a value for every placeholder but the base, as sent
   * @return the location, or empty if a value cannot be used in it
   */
  public Optional<String> expand(URI base, Map<String, String> variables) {
    return leadsTo(base) ? fill(base, variables, null) : safely(base, variables, null);
  }

  /**
   * Fills in the location of what another application shows of a resource.
   *
   * @param resource the URI of the resource, for {@link #RESOURCE}
   * @see #expand(URI, Map)
   */
  public Optional<String> expand(URI base, Map<String, String> variables, String resource) {
    return safely(base, variables, resource);
  }

  private Optional<String> safely(URI base, Map<String, String> variables, String resource) {
    return variables.values().stream().anyMatch(LocationTemplate::hasDotSegment)
        ? Optional.empty()
        : fill(base, variables, resource);
  }

  private Optional<String> fill(URI base, Map<String, String> variables, String resource) {
    for (String name : variablesInHost()) {
      if (!NAME_IN_HOST.matcher(variables.get(name)).matches()) {
        return Optional.empty();
      }
    }
    String location =
        template.replace(
            placeholder -> {
              String name = placeholder.group(1);
              if (UriTemplate.BASE.equals(name)) {
                return base.toString();
              }
              if (resource != null && RESOURCE.equals(name)) {
                return encode(resource, false);
              }
              String value = variables.get(name);
              return placeholder.start() < pathEnd ? value : encode(value, true);
            });
    return Optional.of(location.startsWith("/") ? base + location : location);
  }

  /** Whether the location is below the address of a tenant, whatever the values. */
  private boolean leadsTo(URI base) {
    if (address == null) {
      return true;
    }
    String text = template.text();
    return address.scheme().equalsIgnoreCase(base.getScheme())
        && address.host().text().equalsIgnoreCase(base.getHost())
        && port(address.scheme(), address.port()) == port(address.scheme(), base.getPort())
        && text.substring(text.indexOf('/', text.indexOf("://") + 3))
            .startsWith(base.getRawPath() + "/");
  }

  private static int port(String scheme, int port) {
    return port >= 0 ? port : "https".equals(scheme) ? 443 : 80;
  }

  /**
   * Whether a value has a segment {@code .} or {@code ..}, with which a browser goes up. It also
   * reads a backslash as the end of a segment, and an encoded dot as a dot. An encoded slash is
   * none to a browser, but it can be to the server that the location leads to.
   */
  private static boolean hasDotSegment(String value) {
    String decoded =
        value.replaceAll("%2[eE]", ".").replaceAll("%2[fF]", "/").replaceAll("%5[cC]", "/");
    List<String> segments = Arrays.asList(decoded.split("[/\\\\]", -1));
    return segments.contains(".") || segments.contains("..");
  }

  /**
   * Encodes all that could have a meaning in a query or a fragment.
   *
   * @param keepEncoded whether a <code>%XX</code> stays as it is, because the value is a part of a
   *     URL
   */
  private static String encode(String value, boolean keepEncoded) {
    StringBuilder encoded = new StringBuilder();
    Matcher already = ENCODED.matcher(value);
    int i = 0;
    while (i < value.length()) {
      if (keepEncoded && already.region(i, value.length()).lookingAt()) {
        encoded.append(already.group());
        i = already.end();
        continue;
      }
      int character = value.codePointAt(i);
      i += Character.charCount(character);
      if (isUnreserved(character)) {
        encoded.appendCodePoint(character);
      } else {
        for (byte part : Character.toString(character).getBytes(StandardCharsets.UTF_8)) {
          encoded.append('%').append(HexFormat.of().withUpperCase().toHexDigits(part));
        }
      }
    }
    return encoded.toString();
  }

  private static boolean isUnreserved(int character) {
    return (character >= 'a' && character <= 'z')
        || (character >= 'A' && character <= 'Z')
        || (character >= '0' && character <= '9')
        || UNRESERVED.indexOf(character) >= 0;
  }

  @Override
  public String toString() {
    return text();
  }
}
