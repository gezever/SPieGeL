package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.UriTemplate;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import java.util.Objects;

/**
 * An endpoint that describes a resource.
 *
 * @param key the key of the endpoint
 * @param path the template of its path
 * @param resource the template of the URI of the resource that it describes
 * @param defaultProfile the profile that applies when a client does not ask for another one
 */
public record DocumentEndpoint(
    String key, PathTemplate path, UriTemplate resource, Profile defaultProfile)
    implements EndpointConfiguration {

  public DocumentEndpoint {
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(resource, "resource");
    Objects.requireNonNull(defaultProfile, "defaultProfile");
  }
}
