package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * A tenant as the web adapter sees it.
 *
 * @param name the name of the tenant in the configuration
 * @param base the public address of the tenant, without a slash at the end; every URL in a response
 *     starts with it
 * @param match how to recognise a request for this tenant
 * @param maxAge how long clients and caches outside SPieGeL may use a response
 * @param maxTriples the ceiling of its descriptions, which also bounds what is repeated in JSON-LD
 * @param contexts the contexts for its JSON-LD, or {@code null} if it has none
 * @param identityProvider the name of the identity provider of its callers, or {@code null} if
 *     everybody is anonymous
 * @param pages what its pages for people need besides the data
 * @param endpoints the endpoints of the tenant
 */
public record TenantConfiguration(
    String name,
    URI base,
    TenantMatch match,
    Duration maxAge,
    int maxTriples,
    JsonLdContexts contexts,
    String identityProvider,
    PageConfiguration pages,
    List<EndpointConfiguration> endpoints) {

  public TenantConfiguration {
    endpoints = List.copyOf(endpoints);
  }

  /** Whether its answers can depend on who the caller is. */
  public boolean hasAccess() {
    return identityProvider != null;
  }

  /**
   * How long a browser may show a page without asking. Somebody who logs in or out must not see the
   * page from before, and a browser does not know that a gateway adds a token (AC-1.9 of feature
   * 011).
   */
  public Duration maxAgeOfPages() {
    return hasAccess() ? Duration.ZERO : maxAge;
  }
}
