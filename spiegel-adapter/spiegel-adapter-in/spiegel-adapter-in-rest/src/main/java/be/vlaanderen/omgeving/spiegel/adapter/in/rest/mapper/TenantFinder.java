package be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Finds the tenant of a request (ADR 0031, decision 6). */
@Component
public final class TenantFinder {

  /** The longest path prefix first, and then a rule with a host name before one without. */
  private static final Comparator<TenantConfiguration> MOST_SPECIFIC_FIRST =
      Comparator.<TenantConfiguration>comparingInt(t -> -t.match().pathPrefix().length())
          .thenComparing(t -> t.match().host() == null);

  private final List<TenantConfiguration> tenants;

  TenantFinder(RestAdapterConfiguration configuration) {
    tenants = configuration.tenants().stream().sorted(MOST_SPECIFIC_FIRST).toList();
  }

  /** The tenant of a request, also if Tomcat could not read all of it. */
  public Optional<TenantConfiguration> find(HttpServletRequest request) {
    String path = RequestFilter.path(request);
    return request.getServerName() == null || path == null
        ? Optional.empty()
        : find(request.getServerName(), path);
  }

  /**
   * Finds the most specific tenant that a request matches.
   *
   * @param host the host name of the request
   * @param path the path of the request, as sent
   */
  public Optional<TenantConfiguration> find(String host, String path) {
    return tenants.stream().filter(candidate -> matches(candidate.match(), host, path)).findFirst();
  }

  private static boolean matches(TenantMatch match, String host, String path) {
    return (match.host() == null || match.host().equals(host.toLowerCase(Locale.ROOT)))
        && (match.pathPrefix().isEmpty() || path.startsWith(match.pathPrefix() + "/"));
  }
}
