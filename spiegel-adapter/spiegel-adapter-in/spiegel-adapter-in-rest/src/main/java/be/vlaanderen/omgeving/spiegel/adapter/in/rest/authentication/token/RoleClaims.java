package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds the roles of a caller among the claims of a token. */
record RoleClaims(List<String> paths) {

  /** The claims that OAuth defines as one text with spaces in between (RFC 8693, section 4.2). */
  private static final Set<String> SCOPES = Set.of("scope", "scp");

  /**
   * All roles of all claims together. A claim is a list, or a text that is one role. Only a scope
   * is split at its spaces: in any other claim, a part of the name of a role could be another role.
   */
  Set<String> read(Map<String, Object> claims) {
    Set<String> roles = new HashSet<>();
    for (String path : paths) {
      switch (find(claims, path)) {
        case String text ->
            roles.addAll(
                isScope(path) ? List.of(text.strip().split("\\s+")) : List.of(text.strip()));
        case Collection<?> values ->
            values.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .forEach(roles::add);
        case null, default -> {}
      }
    }
    roles.remove("");
    return Set.copyOf(roles);
  }

  private static boolean isScope(String path) {
    return SCOPES.contains(path.substring(path.lastIndexOf('.') + 1));
  }

  /** The names of claims can have dots too, such as that of an application or a URL. */
  private static Object find(Map<?, ?> claims, String path) {
    Object whole = claims.get(path);
    if (whole != null) {
      return whole;
    }
    for (int dot = path.indexOf('.'); dot >= 0; dot = path.indexOf('.', dot + 1)) {
      if (claims.get(path.substring(0, dot)) instanceof Map<?, ?> within) {
        Object found = find(within, path.substring(dot + 1));
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }
}
