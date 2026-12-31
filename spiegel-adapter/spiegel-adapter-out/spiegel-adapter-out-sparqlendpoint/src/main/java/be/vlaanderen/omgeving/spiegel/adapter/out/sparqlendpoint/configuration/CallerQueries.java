package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.util.Map;

/**
 * What holds for the queries of callers on one SPARQL endpoint.
 *
 * @param prefixes the namespaces of the prefixes that a query may use without declaring them
 * @param maxResults the highest number of rows or triples in a result
 */
public record CallerQueries(Map<String, String> prefixes, int maxResults) {

  public CallerQueries {
    prefixes = Map.copyOf(prefixes);
  }
}
