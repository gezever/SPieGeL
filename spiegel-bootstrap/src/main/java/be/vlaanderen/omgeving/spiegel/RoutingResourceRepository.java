package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.LabelRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import org.apache.jena.graph.Graph;

/**
 * Passes each resource on to the repository of the data source that its endpoint uses (ADR 0029).
 *
 * @param byEndpoint the repositories by the key of the endpoint
 */
record RoutingResourceRepository(Map<String, SparqlEndpointRepository> byEndpoint)
    implements ResourceRepository, LabelRepository {

  RoutingResourceRepository {
    byEndpoint = Map.copyOf(byEndpoint);
  }

  @Override
  public Optional<Description> findByResource(
      UserContext userContext, SpResource resource, Profile profile) {
    return byEndpoint.get(resource.endpoint()).findByResource(userContext, resource, profile);
  }

  @Override
  public Optional<Description> findPage(
      UserContext userContext, SpResource resource, ListPage page) {
    return byEndpoint.get(resource.endpoint()).findPage(userContext, resource, page);
  }

  @Override
  public Graph findLabels(UserContext userContext, String endpoint, Collection<String> terms) {
    return byEndpoint.get(endpoint).findLabels(userContext, endpoint, terms);
  }
}
