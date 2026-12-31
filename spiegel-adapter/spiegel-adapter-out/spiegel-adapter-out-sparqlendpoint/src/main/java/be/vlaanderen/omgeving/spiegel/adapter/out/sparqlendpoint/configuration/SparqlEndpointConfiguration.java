package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/**
 * A SPARQL endpoint to read from, with the queries that run on it.
 *
 * @param name the name of the data source in the configuration
 * @param url the address for SPARQL 1.1 Protocol queries
 * @param timeout how long to wait for the answer to one query
 * @param pool the bounds on its use
 * @param credentials the account, or {@code null} if the data source asks for none
 * @param queries the queries of each endpoint that reads from this data source, by endpoint key
 * @param callerPool the bounds on its use for the queries of callers, next to {@code pool}
 * @param callerQueries what holds for the queries of callers, by the key of the SPARQL endpoint
 */
public record SparqlEndpointConfiguration(
    String name,
    URI url,
    Duration timeout,
    PoolConfiguration pool,
    Credentials credentials,
    Map<String, DescriptionQueries> queries,
    PoolConfiguration callerPool,
    Map<String, CallerQueries> callerQueries) {

  public SparqlEndpointConfiguration {
    queries = Map.copyOf(queries);
    callerQueries = Map.copyOf(callerQueries);
  }
}
