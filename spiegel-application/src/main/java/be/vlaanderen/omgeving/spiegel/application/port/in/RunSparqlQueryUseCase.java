package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;

/** Runs a query of a caller (ADR 0011). */
public interface RunSparqlQueryUseCase {

  /**
   * Checks a query. It runs only when the caller says so, who first needs to know its form to
   * choose a format.
   *
   * @param userContext the caller
   * @param endpoint the key of the SPARQL endpoint that got the query
   * @throws InvalidQueryException if the query may not run
   */
  PreparedQuery prepare(UserContext userContext, String endpoint, SparqlQuery query);
}
