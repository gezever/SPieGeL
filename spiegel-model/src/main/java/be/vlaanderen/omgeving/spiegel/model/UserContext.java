package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;
import java.util.Set;

/**
 * Who performs a request, and the {@linkplain #roles() roles} that they have. The core derives
 * their {@link AccessLevel} from these.
 *
 * @param username tells callers apart, or is empty for one who is not known; never {@code null}
 * @param roles the roles of the caller; never {@code null}, but may be empty
 */
public record UserContext(String username, Set<String> roles) {

  /** A caller who is not authenticated, and so may only see what is public. */
  public static final UserContext ANONYMOUS = new UserContext("", Set.of());

  public UserContext {
    if (username == null) {
      throw new IllegalArgumentException("Username cannot be null");
    }
    if (roles == null) {
      throw new IllegalArgumentException("Roles cannot be null");
    }
  }

  public static UserContext of(String username, Set<String> roles) {
    return new UserContext(username, roles);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UserContext that = (UserContext) o;
    return Objects.equals(username, that.username) && Objects.equals(roles, that.roles);
  }

  @Override
  public int hashCode() {
    return Objects.hash(username, roles);
  }

  /** Leaves the name out, so that it never ends up in a log (NFR-PRIV-02). */
  @Override
  public String toString() {
    return "UserContext[roles=" + roles + "]";
  }
}
