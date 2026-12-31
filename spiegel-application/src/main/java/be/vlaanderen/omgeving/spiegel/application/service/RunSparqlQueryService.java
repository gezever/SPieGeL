package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Objects;

/**
 * Application service that implements {@link RunSparqlQueryUseCase}.
 *
 * <p>It passes the query on. What a query means and what bounds it is for the data source and its
 * adapter; the results are not stored.
 */
public class RunSparqlQueryService implements RunSparqlQueryUseCase {

  private final QueryRepository queries;

  public RunSparqlQueryService(QueryRepository queries) {
    this.queries = Objects.requireNonNull(queries, "queries");
  }

  @Override
  public PreparedQuery prepare(UserContext userContext, String endpoint, SparqlQuery query) {
    return queries.prepare(userContext, endpoint, query);
  }
}
