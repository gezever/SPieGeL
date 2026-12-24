package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfFormat;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import org.springframework.web.util.UriUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The template of an endpoint's path, such as {@code /doc/{concept}/{id:[0-9]+}} or {@code
 * /eli/{*path}}.
 *
 * <p>Spring chooses the route of a request with the same template. It decodes the variables,
 * however, while a resource's URI is built from the path as it was sent. This class therefore reads
 * the values from the raw path. It matches patterns against the decoded value of a segment.
 */
public final class PathTemplate {

  private static final Pattern VARIABLE =
      Pattern.compile("\\{(\\*?)([A-Za-z_][A-Za-z0-9_]*)(?::(.+))?}", Pattern.DOTALL);

  /** What a template may hold literally: no wildcards, no escapes and no path parameters. */
  private static final Pattern LITERAL = Pattern.compile("[A-Za-z0-9\\-._~!$&'()+,=:@]+");

  /** What RFC 3986 allows in a path segment. */
  private static final Pattern URI_SEGMENT =
      Pattern.compile("(?:[A-Za-z0-9\\-._~!$&'()*+,;=:@]|%[0-9A-Fa-f]{2})+");

  private record Segment(String literal, String variable, Pattern pattern) {

    boolean matches(String decoded) {
      return literal != null
          ? literal.equals(decoded)
          : pattern == null || pattern.matcher(decoded).matches();
    }

    boolean differsFrom(Segment other) {
      return literal != null && other.literal != null && !literal.equals(other.literal);
    }
  }

  private final String text;
  private final List<Segment> segments;
  private final String multiSegmentVariable;

  private PathTemplate(String text, List<Segment> segments, String multiSegmentVariable) {
    this.text = text;
    this.segments = List.copyOf(segments);
    this.multiSegmentVariable = multiSegmentVariable;
  }

  /**
   * Reads a template.
   *
   * @throws IllegalArgumentException if the template is not valid; the message says why
   */
  public static PathTemplate parse(String text) {
    if (!text.startsWith("/")) {
      throw new IllegalArgumentException("must start with '/'");
    }
    if (text.endsWith("/")) {
      throw new IllegalArgumentException("must not end with '/'");
    }
    List<Segment> segments = new ArrayList<>();
    Set<String> names = new HashSet<>();
    String multiSegmentVariable = null;
    for (String part : text.substring(1).split("/", -1)) {
      if (multiSegmentVariable != null) {
        throw new IllegalArgumentException(
            "nothing may follow the variable '{*" + multiSegmentVariable + "}'");
      }
      Matcher variable = VARIABLE.matcher(part);
      if (!variable.matches()) {
        segments.add(literal(part));
        continue;
      }
      String name = variable.group(2);
      if (!names.add(name)) {
        throw new IllegalArgumentException("uses the variable '" + name + "' twice");
      }
      if (name.equals(UriTemplate.BASE)) {
        throw new IllegalArgumentException("must not have a variable called 'base'");
      }
      if (variable.group(1).isEmpty()) {
        segments.add(new Segment(null, name, pattern(name, variable.group(3))));
      } else if (variable.group(3) == null) {
        multiSegmentVariable = name;
      } else {
        throw new IllegalArgumentException("the variable '" + name + "' cannot have a pattern");
      }
    }
    if (multiSegmentVariable == null && RdfFormat.ofSuffix(text).isPresent()) {
      throw new IllegalArgumentException("must not end in the suffix of a format");
    }
    PathTemplate template = new PathTemplate(text, segments, multiSegmentVariable);
    template.springPattern();
    return template;
  }

  private static Segment literal(String part) {
    if (part.isEmpty()) {
      throw new IllegalArgumentException("has an empty segment");
    }
    if (part.contains("{")) {
      throw new IllegalArgumentException(
          "the segment '"
              + part
              + "' is not valid: a variable takes a whole segment, and its pattern has no '/'");
    }
    if (!LITERAL.matcher(part).matches()) {
      throw new IllegalArgumentException(
          "the segment '" + part + "' has a character that is not allowed");
    }
    return new Segment(part, null, null);
  }

  private static Pattern pattern(String name, String regex) {
    if (regex == null) {
      return null;
    }
    Pattern pattern;
    try {
      pattern = Pattern.compile(regex);
    } catch (PatternSyntaxException e) {
      throw new IllegalArgumentException(
          "the pattern of the variable '" + name + "' does not compile: " + e.getDescription());
    }
    if (pattern.matcher("").groupCount() > 0) {
      throw new IllegalArgumentException(
          "the pattern of the variable '" + name + "' has a capturing group, use (?:…) instead");
    }
    return pattern;
  }

  /**
   * Matches a path.
   *
   * <p>A format suffix is taken off first, so a value never ends in one. A trailing slash, an empty
   * segment, or a character that a URI does not allow means that the path does not match.
   *
   * @param rawPath the path as it was sent, without the tenant's path prefix
   */
  public Optional<PathMatch> match(String rawPath) {
    Optional<RdfFormat> suffix = RdfFormat.ofSuffix(rawPath);
    String path =
        suffix
            .map(format -> rawPath.substring(0, rawPath.length() - format.suffix().length()))
            .orElse(rawPath);
    if (!path.startsWith("/")) {
      return Optional.empty();
    }
    String[] parts = path.substring(1).split("/", -1);
    boolean sizeFits =
        multiSegmentVariable == null
            ? parts.length == segments.size()
            : parts.length > segments.size();
    if (!sizeFits) {
      return Optional.empty();
    }
    Map<String, String> variables = new LinkedHashMap<>();
    for (int i = 0; i < parts.length; i++) {
      if (!URI_SEGMENT.matcher(parts[i]).matches()) {
        return Optional.empty();
      }
      String decoded = UriUtils.decode(parts[i], StandardCharsets.UTF_8);
      if (decoded.equals(".") || decoded.equals("..")) {
        return Optional.empty();
      }
      if (i < segments.size()) {
        Segment segment = segments.get(i);
        if (!segment.matches(decoded)) {
          return Optional.empty();
        }
        if (segment.variable() != null) {
          variables.put(segment.variable(), parts[i]);
        }
      }
    }
    if (multiSegmentVariable != null) {
      variables.put(
          multiSegmentVariable,
          String.join("/", List.of(parts).subList(segments.size(), parts.length)));
    }
    return Optional.of(new PathMatch(path, suffix.orElse(null), variables));
  }

  /**
   * Tells whether a path may match both templates while neither takes precedence.
   *
   * <p>The check is cautious: only a literal segment tells two templates apart. Whether two
   * patterns can match the same value is not examined.
   */
  public boolean conflictsWith(PathTemplate other) {
    if (PathPattern.SPECIFICITY_COMPARATOR.compare(springPattern(), other.springPattern()) != 0) {
      return false;
    }
    if (!isMultiSegment() && segments.size() != other.segments.size()) {
      return false;
    }
    for (int i = 0; i < Math.min(segments.size(), other.segments.size()); i++) {
      if (segments.get(i).differsFrom(other.segments.get(i))) {
        return false;
      }
    }
    return true;
  }

  private PathPattern springPattern() {
    return PathPatternParser.defaultInstance.parse(route());
  }

  /**
   * The template for Spring's routes, without the patterns of its variables.
   *
   * <p>In a segment with a format suffix, Spring counts the text of a pattern as length, so that a
   * path with a suffix could go to another endpoint than the same path without. {@link
   * EndpointCondition} matches the patterns.
   */
  String route() {
    String route =
        segments.stream()
            .map(
                segment ->
                    segment.literal() != null ? segment.literal() : "{" + segment.variable() + "}")
            .collect(Collectors.joining("/", "/", ""));
    if (multiSegmentVariable == null) {
      return route;
    }
    return (segments.isEmpty() ? "" : route) + "/{*" + multiSegmentVariable + "}";
  }

  /** Whether the template ends in a variable that takes the rest of the path. */
  public boolean isMultiSegment() {
    return multiSegmentVariable != null;
  }

  /** The names of the variables. */
  public Set<String> variables() {
    Set<String> names =
        segments.stream()
            .map(Segment::variable)
            .filter(name -> name != null)
            .collect(Collectors.toSet());
    if (multiSegmentVariable != null) {
      names.add(multiSegmentVariable);
    }
    return names;
  }

  /** The template as configured. */
  @Override
  public String toString() {
    return text;
  }
}
