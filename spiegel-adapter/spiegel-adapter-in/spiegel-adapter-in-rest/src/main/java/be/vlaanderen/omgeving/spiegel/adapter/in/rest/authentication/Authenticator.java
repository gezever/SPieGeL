package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication;

import be.vlaanderen.omgeving.spiegel.model.UserContext;
import jakarta.servlet.http.HttpServletRequest;

/**
 * One way in which callers prove who they are. All that is specific to it stays behind this
 * interface, so that there can be another one (feature 011).
 */
public interface Authenticator {

  /**
   * Returns who sent a request, or {@link UserContext#ANONYMOUS} if nothing in it says so. The
   * username tells callers apart, and is not meant for people.
   *
   * @throws be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException if the proof is
   *     not valid
   * @throws be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException if the proof
   *     cannot be checked now
   */
  UserContext authenticate(HttpServletRequest request);
}
