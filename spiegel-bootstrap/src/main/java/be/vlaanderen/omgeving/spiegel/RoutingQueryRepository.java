package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Map;

/**
 * Passes each query on to the repository of the data source that its endpoint uses (ADR 0029).
 *
 * @param byEndpoint the repositories by the key of the endpoint
 */
record RoutingQueryRepository(Map<String, QueryRepository> byEndpoint) implements QueryRepository {

  RoutingQueryRepository {
    byEndpoint = Map.copyOf(byEndpoint);
  }

  @Override
  public PreparedQuery prepare(UserContext userContext, String endpoint, SparqlQuery query) {
    return byEndpoint.get(endpoint).prepare(userContext, endpoint, query);
  }
}
