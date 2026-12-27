package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.TenantFinder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.mvc.condition.RequestCondition;

/**
 * Limits a route to the requests for one tenant. The tenant is found first, then the endpoint (ADR
 * 0031, decision 6): when several tenants match a request, only the routes of the first one do.
 *
 * @param tenant the name of the tenant
 * @param tenants finds the tenant of a request
 */
record TenantCondition(String tenant, TenantFinder tenants)
    implements RequestCondition<TenantCondition> {

  @Override
  public TenantCondition getMatchingCondition(HttpServletRequest request) {
    return tenants
        .find(request.getServerName(), request.getRequestURI())
        .filter(found -> found.name().equals(tenant))
        .map(found -> this)
        .orElse(null);
  }

  @Override
  public TenantCondition combine(TenantCondition other) {
    return other;
  }

  /** Routes that match the same request are of the same tenant, so this does not order them. */
  @Override
  public int compareTo(TenantCondition other, HttpServletRequest request) {
    return 0;
  }
}
