package be.vlaanderen.omgeving.spiegel.model;

import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;

/** A caller's query that has been checked, and can be run. There is no other way to run one. */
public interface PreparedQuery {

  QueryForm form();

  /**
   * Runs the query.
   *
   * @return the result, which fits the form. It is complete, or says that it is not
   * @throws InvalidQueryException if the data source cannot run this query
   * @throws SourceFailedException if the data source fails, is too slow or already runs too many
   *     queries. An answer that breaks off is such a failure too
   */
  QueryResult run();
}
