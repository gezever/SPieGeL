package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.util.List;
import java.util.Objects;

/**
 * A tenant and its endpoints.
 *
 * @param name the name of the tenant
 * @param base the public address of the tenant, without a trailing slash. Every URL that SPieGeL
 *     sends starts with it
 * @param host the host name of the requests for this tenant, or {@code null} for any host
 * @param pathPrefix the internal path prefix of the requests for this tenant, or an empty string
 * @param endpoints the endpoints
 */
public record TenantConfiguration(
    String name,
    String base,
    String host,
    String pathPrefix,
    List<EndpointConfiguration> endpoints) {

  public TenantConfiguration {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(base, "base");
    Objects.requireNonNull(pathPrefix, "pathPrefix");
    endpoints = List.copyOf(endpoints);
  }
}
