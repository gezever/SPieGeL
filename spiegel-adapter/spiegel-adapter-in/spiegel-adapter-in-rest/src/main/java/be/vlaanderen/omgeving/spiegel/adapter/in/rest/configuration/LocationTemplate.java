package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
   * one that the configuration chose. It cannot tell whether others can get a name in that domain,
   * as in {@code github.io}. The last is not a number, which would make it an IP address.
   */
  private static final Pattern REST_OF_HOST =
      Pattern.compile("[A-Za-z0-9-]*(?:\\.[A-Za-z0-9-]+)+\\.[A-Za-z][A-Za-z0-9-]*");

  /** A value that is one name, or a part of one, in a host. */
  private static final Pattern NAME_IN_HOST =
      Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?");

  private static final Pattern ENCODED = Pattern.compile("%[0-9A-Fa-f]{2}");
  private static final String UNRESERVED = "-._~";

  /** Any number of segments, in the notation of {@link PathTemplate}. */
  private static final String REST = "{*rest}";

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
   * tenant, and the tenant has the whole host, a value may have a segment {@code ..}, because it
   * leads to SPieGeL again.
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

  /**
   * Whether an endpoint of a tenant can get the requests for this location. The check is cautious:
   * a segment with a variable can be anything.
   *
   * @param base the public address of the tenant
   * @param from the path with the variables of this location
   * @param endpoint the path of the endpoint
   * @param withSuffix whether the endpoint also answers its paths with a format suffix
   */
  public boolean canLeadTo(URI base, PathTemplate from, PathTemplate endpoint, boolean withSuffix) {
    if (address != null && !canBeOn(base, from)) {
      return false;
    }
    List<String> segments = segmentsOnTenant(base, from);
    if (segments == null || (!segments.isEmpty() && segments.getLast().isEmpty())) {
      // Outside the path of the tenant, or with a final slash, which no endpoint answers
      return false;
    }
    if (endpoint.overlaps(path(segments))) {
      return true;
    }
    if (!withSuffix || segments.isEmpty()) {
      return false;
    }
    String last = PathTemplate.FORMAT_SUFFIX.matcher(segments.removeLast()).replaceFirst("");
    segments.add(last);
    return !last.isEmpty() && endpoint.overlaps(path(segments));
  }

  /**
   * Whether the location is below a folder of a tenant, that is, in a segment that is plain text.
   *
   * @see #canLeadTo
   */
  public boolean isBelow(URI base, PathTemplate from, String folder) {
    if (address != null && !canBeOn(base, from)) {
      return false;
    }
    List<String> segments = segmentsOnTenant(base, from);
    return segments != null && segments.size() > 1 && segments.getFirst().equals(folder);
  }

  private static PathTemplate path(List<String> segments) {
    return PathTemplate.parse("/" + String.join("/", segments));
  }

  /** Whether the address, with some values, is the server of a tenant. */
  private boolean canBeOn(URI base, PathTemplate from) {
    int port = port(address.scheme(), address.port());
    int portOfBase = port(base.getScheme(), base.getPort());
    // A proxy often sends http to https, or the other way round, so these are one server
    boolean usual = (port == 80 || port == 443) && (portOfBase == 80 || portOfBase == 443);
    if (port != portOfBase && !usual) {
      return false;
    }
    String shape = "\\Q" + address.host().replace(name -> "\\E([A-Za-z0-9-]+)\\Q") + "\\E";
    Matcher host =
        Pattern.compile(shape, Pattern.CASE_INSENSITIVE).matcher(String.valueOf(base.getHost()));
    if (!host.matches()) {
      return false;
    }
    // With several variables, it is not clear which part of the host belongs to which
    return host.groupCount() != 1
        || from.accepts(address.host().variables().iterator().next(), host.group(1));
  }

  /**
   * The path of this location below the address of a tenant, as the segments of a {@link
   * PathTemplate}, or {@code null} if it is not below it. After a final slash, the last one is
   * empty.
   */
  private List<String> segmentsOnTenant(URI base, PathTemplate from) {
    String text = template.text();
    int start =
        address != null
            ? text.indexOf('/', text.indexOf("://") + 3)
            : text.startsWith("/") ? 0 : text.indexOf('/');
    List<String> segments = new ArrayList<>();
    for (String segment : text.substring(start + 1, pathEnd).split("/", -1)) {
      Set<String> variables = new UriTemplate(segment).variables();
      if (variables.contains(UriTemplate.BASE)
          || variables.stream().anyMatch(from::isForSeveralSegments)) {
        segments.add(REST);
        break;
      }
      segments.add(PathTemplate.isPlain(segment) ? segment : "{any" + segments.size() + "}");
    }
    if (address != null && !base.getRawPath().isEmpty()) {
      for (String part : base.getRawPath().substring(1).split("/", -1)) {
        if (segments.isEmpty()) {
          return null;
        }
        String first = segments.getFirst();
        if (first.equals(REST)) {
          break;
        }
        if (!first.equals(part) && !first.startsWith("{")) {
          return null;
        }
        segments.removeFirst();
      }
    }
    if (text.charAt(pathEnd - 1) == '/' && !segments.isEmpty() && !segments.contains(REST)) {
      segments.removeLast();
      if (!segments.isEmpty()) {
        segments.add("");
      }
    }
    return segments;
  }

  /**
   * Whether the location is on the address of a tenant, whatever the values. That of a tenant with
   * a path does not count, because a value could lead out of that path.
   */
  private boolean leadsTo(URI base) {
    if (!base.getRawPath().isEmpty()) {
      return false;
    }
    return address == null
        || (address.scheme().equalsIgnoreCase(base.getScheme())
            && address.host().text().equalsIgnoreCase(base.getHost())
            && port(address.scheme(), address.port()) == port(address.scheme(), base.getPort()));
  }

  private static int port(String scheme, int port) {
    return port >= 0 ? port : "https".equalsIgnoreCase(scheme) ? 443 : 80;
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
