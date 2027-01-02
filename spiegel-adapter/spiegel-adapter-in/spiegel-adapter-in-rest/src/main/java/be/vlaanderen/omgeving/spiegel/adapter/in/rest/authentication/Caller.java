package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.http.CacheControl;

/**
 * Who sent a request, and the access level of the answer. It is determined once per request, and
 * every answer uses it, so that no cache gives the answer of one level to a caller of another.
 *
 * @param user the caller
 * @param level the level that the endpoint has for this caller. It can be lower than what their
 *     roles give, and then the answer is as public as that lower level
 * @param client tells clients apart for the limits. It can be an address, so it must not be logged
 */
public record Caller(UserContext user, AccessLevel level, String client) {

  private static final String ATTRIBUTE = Caller.class.getName();

  /** For a request that was refused before it was known who sent it. */
  private static final Caller UNKNOWN = new Caller(UserContext.ANONYMOUS, AccessLevel.PUBLIC, "");

  /** The caller of a request, who only sees what is public until {@link #remember} was called. */
  public static Caller of(HttpServletRequest request) {
    return Objects.requireNonNullElse((Caller) request.getAttribute(ATTRIBUTE), UNKNOWN);
  }

  public void remember(HttpServletRequest request) {
    request.setAttribute(ATTRIBUTE, this);
  }

  public boolean isPublic() {
    return level == AccessLevel.PUBLIC;
  }

  /** Lets every cache keep an answer, or only that of the caller if it is not public. */
  public CacheControl shared(CacheControl control) {
    return isPublic() ? control.cachePublic() : control.cachePrivate();
  }

  /** Keeps an answer that is not public out of shared caches, and leaves a public one as it is. */
  public CacheControl own(CacheControl control) {
    return isPublic() ? control : control.cachePrivate();
  }
}
