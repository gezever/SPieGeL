package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Caller;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Makes the responses that send a client on. */
final class Redirects {

  /**
   * The longest location, in characters. Tomcat has 8 kB for all headers of a response, and fails
   * without a proper error if they do not fit. A location can be longer than the request, because
   * its values are encoded.
   */
  private static final int MAX_LENGTH = 7_000;

  private Redirects() {}

  /**
   * @param location as text, because a URI object would refuse or rewrite some values that clients
   *     send
   * @throws ProblemException if the location is too long
   */
  static ResponseEntity.HeadersBuilder<?> to(
      String location, TenantConfiguration tenant, Caller caller) {
    if (location.length() > MAX_LENGTH) {
      throw new ProblemException(
          ProblemType.INVALID_REQUEST, "The URL to redirect to would be too long.");
    }
    return ResponseEntity.status(HttpStatus.SEE_OTHER)
        .cacheControl(caller.shared(CacheControl.maxAge(tenant.maxAge())))
        .header(HttpHeaders.LOCATION, location);
  }
}
