package be.vlaanderen.omgeving.spiegel.model;

import java.util.List;
import java.util.Objects;

/**
 * A SPARQL query as a caller sends it. Nobody has checked it yet.
 *
 * @param text the query
 * @param defaultGraphs the IRIs of the graphs that together are the default graph; without any, the
 *     query or the data source decides
 * @param namedGraphs the IRIs of the named graphs
 */
public record SparqlQuery(String text, List<String> defaultGraphs, List<String> namedGraphs) {

  public SparqlQuery {
    Objects.requireNonNull(text, "text");
    defaultGraphs = List.copyOf(defaultGraphs);
    namedGraphs = List.copyOf(namedGraphs);
  }

  @Override
  public String toString() {
    return "SparqlQuery"; // a query can hold what may not be in a log (ADR 0018)
  }
}
