package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathTemplate;

/** An endpoint of a tenant (ADR 0031). Each kind has its own configuration. */
public sealed interface EndpointConfiguration permits DocumentEndpoint, RedirectEndpoint {

  /** The key that identifies the endpoint among those of all tenants. */
  String key();

  /** The template of the endpoint's path, without the tenant's path prefix. */
  PathTemplate path();
}
