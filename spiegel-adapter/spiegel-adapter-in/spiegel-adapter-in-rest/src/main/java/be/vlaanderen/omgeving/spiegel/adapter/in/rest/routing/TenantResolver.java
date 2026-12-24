package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Finds the tenant of a request, by path prefix and host name (ADR 0031, decision 6).
 *
 * <p>A path prefix wins from a host name alone, a longer prefix from a shorter one, and a prefix
 * with a host name from the same prefix without one.
 */
public final class TenantResolver {

  private final List<TenantConfiguration> tenants;

  public TenantResolver(List<TenantConfiguration> tenants) {
    this.tenants =
        tenants.stream()
            .sorted(
                Comparator.<TenantConfiguration>comparingInt(t -> -t.pathPrefix().length())
                    .thenComparing(t -> t.host() == null))
            .toList();
  }

  /** Returns the tenant that a request is for. */
  public Optional<TenantConfiguration> resolve(HttpServletRequest request) {
    String path = rawPath(request);
    return tenants.stream()
        .filter(tenant -> tenant.host() == null || isHost(request, tenant.host()))
        .filter(tenant -> path.startsWith(tenant.pathPrefix() + "/"))
        .findFirst();
  }

  /** Matches a request against an endpoint, if it is for the tenant of that endpoint. */
  public Optional<PathMatch> match(
      HttpServletRequest request, TenantConfiguration tenant, EndpointConfiguration endpoint) {
    return resolve(request)
        .filter(tenant::equals)
        .flatMap(
            found ->
                endpoint.path().match(rawPath(request).substring(found.pathPrefix().length())));
  }

  private static boolean isHost(HttpServletRequest request, String host) {
    return host.equalsIgnoreCase(request.getServerName());
  }

  /** The path as it was sent, still percent-encoded. */
  private static String rawPath(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }
}
