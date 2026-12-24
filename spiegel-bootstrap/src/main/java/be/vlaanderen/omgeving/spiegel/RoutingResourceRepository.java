package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Map;
import java.util.Optional;
import org.apache.jena.graph.Graph;

/** Passes each resource on to the repository of the endpoint that describes it (ADR 0029). */
class RoutingResourceRepository implements ResourceRepository {

  private final Map<String, ResourceRepository> repositories;

  /**
   * Creates the repository.
   *
   * @param repositories the repositories, by the key of the endpoint
   */
  RoutingResourceRepository(Map<String, ResourceRepository> repositories) {
    this.repositories = Map.copyOf(repositories);
  }

  @Override
  public Optional<Graph> findByResource(
      UserContext userContext, SpResource resource, Profile profile) {
    ResourceRepository repository = repositories.get(resource.endpoint());
    if (repository == null) {
      throw new IllegalStateException(
          "No data source is configured for the endpoint " + resource.endpoint());
    }
    return repository.findByResource(userContext, resource, profile);
  }
}
