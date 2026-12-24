package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The template of an absolute URI, such as {@code {base}/id/{concept}/{id}}. Its variables are
 * those of the endpoint's path.
 */
public final class UriTemplate {

  /** The variable that stands for the public address of the tenant. */
  static final String BASE = "base";

  private static final Pattern VARIABLE = Pattern.compile("\\{([^{}]*)}");
  private static final Pattern FIXED_AUTHORITY =
      Pattern.compile("[A-Za-z][A-Za-z0-9+.\\-]*://[^/?#{}]+/.*", Pattern.DOTALL);

  private final String text;

  private UriTemplate(String text) {
    this.text = text;
  }

  /**
   * Reads a template.
   *
   * @param text the template; when it starts with a slash, it is relative to the tenant's base
   * @param base the public address of the tenant
   * @param variables the names of the variables that may be used
   * @throws IllegalArgumentException if the template is not valid; the message says why
   */
  public static UriTemplate parse(String text, String base, Set<String> variables) {
    String absolute = (text.startsWith("/") ? base + text : text).replace("{" + BASE + "}", base);
    Matcher matcher = VARIABLE.matcher(absolute);
    while (matcher.find()) {
      if (!variables.contains(matcher.group(1))) {
        throw new IllegalArgumentException(
            "uses the variable '" + matcher.group(1) + "', which the path does not have");
      }
    }
    if (!FIXED_AUTHORITY.matcher(absolute).matches()) {
      throw new IllegalArgumentException(
          "must be a URI with a scheme, a host without variables, and a path");
    }
    try {
      new URI(matcher.replaceAll("x"));
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("is not a valid URI: " + e.getReason());
    }
    return new UriTemplate(absolute);
  }

  /**
   * Fills in the variables.
   *
   * @param values the values, percent-encoded as they have to appear in the URI
   */
  public String expand(Map<String, String> values) {
    return VARIABLE
        .matcher(text)
        .replaceAll(match -> Matcher.quoteReplacement(values.get(match.group(1))));
  }

  @Override
  public String toString() {
    return text;
  }
}
