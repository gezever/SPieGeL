package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestTrace;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.TenantResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/**
 * Answers the requests for one configured endpoint. Each kind of endpoint has its own subclass.
 *
 * <p>The routes are registered at start-up, so the controllers have no request mappings.
 */
public abstract class EndpointController {

  private static final List<String> METHODS = List.of("GET", "HEAD");

  private final TenantResolver tenants;
  private final TenantConfiguration tenant;
  private final EndpointConfiguration endpoint;

  EndpointController(
      TenantResolver tenants, TenantConfiguration tenant, EndpointConfiguration endpoint) {
    this.tenants = tenants;
    this.tenant = tenant;
    this.endpoint = endpoint;
  }

  /** Handles a request. The servlet container leaves out the body for {@code HEAD}. */
  public final ResponseEntity<byte[]> handle(HttpServletRequest request)
      throws HttpRequestMethodNotSupportedException {
    RequestTrace.of(request).setEndpoint(endpoint.key());
    // Not a condition of the route: Spring would check it before the tenant, and add OPTIONS.
    if (!METHODS.contains(request.getMethod())) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), METHODS);
    }
    return answer(request, tenants.match(request, tenant, endpoint).orElseThrow());
  }

  abstract ResponseEntity<byte[]> answer(HttpServletRequest request, PathMatch match);
}
