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
    PageConfiguration pages,
    List<EndpointConfiguration> endpoints) {

  public TenantConfiguration {
    endpoints = List.copyOf(endpoints);
  }
}
