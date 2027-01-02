package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.time.Duration;
import java.util.Map;

/**
 * A SPARQL endpoint to read from, with the queries that run on it.
 *
 * @param name the name of the data source in the configuration
 * @param levels the address and the account for each access level that the data source has. {@link
 *     AccessLevel#PUBLIC} is always one of them
 * @param timeout how long to wait for the answer to one query
 * @param pool the bounds on its use, for all levels together
 * @param queries the queries of each endpoint that reads from this data source, by endpoint key
 * @param callerPool the bounds on its use for the queries of callers, next to {@code pool}
 * @param callerQueries what holds for the queries of callers, by the key of the SPARQL endpoint
 */
public record SparqlEndpointConfiguration(
    String name,
    Map<AccessLevel, SourceAccess> levels,
    Duration timeout,
    PoolConfiguration pool,
    Map<String, DescriptionQueries> queries,
    PoolConfiguration callerPool,
    Map<String, CallerQueries> callerQueries) {

  public SparqlEndpointConfiguration {
    levels = Map.copyOf(levels);
    queries = Map.copyOf(queries);
    callerQueries = Map.copyOf(callerQueries);
    if (!levels.containsKey(AccessLevel.PUBLIC)) {
      throw new IllegalArgumentException("Data source '" + name + "' has no public level");
    }
  }

  /** Where and how the public level is read. */
  public SourceAccess publicAccess() {
    return levels.get(AccessLevel.PUBLIC);
  }
}
