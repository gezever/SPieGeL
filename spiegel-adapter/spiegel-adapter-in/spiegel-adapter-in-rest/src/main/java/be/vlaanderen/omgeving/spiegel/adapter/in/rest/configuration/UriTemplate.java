package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A URI with placeholders, such as <code>{base}/id/{concept}/{id}</code>, that is filled in with
 * the variables of a {@link PathTemplate} and the address of the tenant, {@value #BASE}.
 *
 * @param text the template as configured
 */
public record UriTemplate(String text) {

  /** The placeholder for the public address of the tenant. */
  public static final String BASE = "base";

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");

  /**
   * @throws IllegalArgumentException if a brace is not part of a placeholder
   */
  public UriTemplate {
    if (PLACEHOLDER.matcher(text).replaceAll("").matches(".*[{}].*")) {
      throw new IllegalArgumentException("a brace in '" + text + "' is not part of a {variable}");
    }
  }

  /** The names of the placeholders, in the order in which they first appear. */
  public Set<String> variables() {
    Set<String> names = new LinkedHashSet<>();
    Matcher matcher = PLACEHOLDER.matcher(text);
    while (matcher.find()) {
      names.add(matcher.group(1));
    }
    return names;
  }

  /**
   * Fills in the placeholders.
   *
   * @param base the public address of the tenant
   * @param variables a value for every other placeholder, already percent-encoded
   */
  public String expand(URI base, Map<String, String> variables) {
    return replace(
        placeholder -> {
          String name = placeholder.group(1);
          return BASE.equals(name) ? base.toString() : variables.get(name);
        });
  }

  /**
   * Replaces the placeholders.
   *
   * @param value what comes in the place of one; its first group is the name
   */
  String replace(Function<MatchResult, String> value) {
    return PLACEHOLDER
        .matcher(text)
        .replaceAll(placeholder -> Matcher.quoteReplacement(value.apply(placeholder)));
  }
}
