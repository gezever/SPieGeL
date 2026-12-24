package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.UriTemplate;
import java.util.Objects;

/**
 * An endpoint that redirects with {@code 303 See Other}.
 *
 * @param key the key of the endpoint
 * @param path the template of its path
 * @param location the template of the URL to which it redirects
 */
public record RedirectEndpoint(String key, PathTemplate path, UriTemplate location)
    implements EndpointConfiguration {

  public RedirectEndpoint {
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(location, "location");
  }
}
