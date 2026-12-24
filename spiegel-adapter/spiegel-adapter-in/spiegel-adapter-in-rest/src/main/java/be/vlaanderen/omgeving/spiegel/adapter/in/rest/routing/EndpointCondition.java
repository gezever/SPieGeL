package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.mvc.condition.RequestCondition;

/**
 * The condition that a request is for the tenant of an endpoint, and that its path as it was sent
 * matches the endpoint's template. It keeps tenants with the same templates apart.
 */
record EndpointCondition(
    TenantResolver tenants, TenantConfiguration tenant, EndpointConfiguration endpoint)
    implements RequestCondition<EndpointCondition> {

  @Override
  public EndpointCondition combine(EndpointCondition other) {
    return other;
  }

  @Override
  public EndpointCondition getMatchingCondition(HttpServletRequest request) {
    return tenants.match(request, tenant, endpoint).isPresent() ? this : null;
  }

  /** The template decides which endpoint wins, never this condition. */
  @Override
  public int compareTo(EndpointCondition other, HttpServletRequest request) {
    return 0;
  }
}
