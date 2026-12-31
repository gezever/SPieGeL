package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.LocationTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/**
 * Answers the requests for one route of a redirect endpoint, without asking a data source whether
 * the resource exists. {@link EndpointRegistrar} creates and registers it.
 */
final class RedirectController implements EndpointController {

  private final EndpointRoute route;
  private final LocationTemplate location;

  RedirectController(EndpointRoute route, LocationTemplate location) {
    this.route = route;
    this.location = location;
  }

  @Override
  public EndpointRoute route() {
    return route;
  }

  @Override
  public RateLimitPort.Kind kind() {
    return RateLimitPort.Kind.REDIRECT;
  }

  public ResponseEntity<Void> redirect(HttpServletRequest request)
      throws HttpRequestMethodNotSupportedException {
    EndpointRoute.checkMethod(request);
    EndpointRoute.Requested requested = route.read(request);
    String target =
        location
            .expand(route.tenant().base(), requested.variables())
            .orElseThrow(() -> new ProblemException(ProblemType.NOT_FOUND));
    String suffix = requested.format() == null ? "" : requested.format().suffix();
    return Redirects.to(extend(target, suffix, request.getQueryString()), route.tenant()).build();
  }

  /** Adds a suffix to the path of a URL, and a query string to its query. */
  private static String extend(String url, String suffix, String query) {
    int fragmentStart = url.indexOf('#') < 0 ? url.length() : url.indexOf('#');
    String fragment = url.substring(fragmentStart);
    String rest = url.substring(0, fragmentStart);
    int pathEnd = rest.indexOf('?') < 0 ? rest.length() : rest.indexOf('?');
    String ownQuery = rest.substring(pathEnd);
    String added = query == null ? "" : (ownQuery.isEmpty() ? "?" : "&") + query;
    return rest.substring(0, pathEnd) + suffix + ownQuery + added + fragment;
  }
}
