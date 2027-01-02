package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;

/** Runs the queries of callers on a data source. */
public interface QueryRepository {

  /**
   * Checks a query against the policy (ADR 0011), without asking the data source.
   *
   * @param level the level at which the query runs. It is one that the data source has; for any
   *     other, an implementation fails
   * @param endpoint the key of the SPARQL endpoint that got the query
   * @throws InvalidQueryException if the query may not run
   */
  PreparedQuery prepare(AccessLevel level, String endpoint, SparqlQuery query);
}
