package be.vlaanderen.omgeving.spiegel;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;

/**
 * Finds the names of roles that do not arrive as they were written. Spring leaves characters such
 * as a colon out of a key that is not between brackets, without saying so. Another role would then
 * get the access level.
 */
final class RoleNames {

  private static final Pattern ROLE =
      Pattern.compile("spiegel\\.tenants.+\\.access\\.roles\\.(?<role>.+)");

  /** What Spring keeps of a key. */
  private static final Pattern KEPT = Pattern.compile("[A-Za-z0-9._-]+");

  private RoleNames() {}

  static List<String> violations(ConfigurableEnvironment environment) {
    return environment.getPropertySources().stream()
        .filter(EnumerablePropertySource.class::isInstance)
        .flatMap(source -> Arrays.stream(((EnumerablePropertySource<?>) source).getPropertyNames()))
        .map(ROLE::matcher)
        .filter(Matcher::matches)
        .map(name -> name.group("role"))
        .filter(role -> !KEPT.matcher(role).matches())
        .distinct()
        .map(role -> "the role '%s' has to be written as \"[%s]\"".formatted(role, role))
        .toList();
  }
}
