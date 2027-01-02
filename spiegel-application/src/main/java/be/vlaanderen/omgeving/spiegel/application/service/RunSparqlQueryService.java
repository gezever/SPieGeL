package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.GetAccessLevelUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Objects;

/**
 * Application service that implements {@link RunSparqlQueryUseCase}.
 *
 * <p>It passes the query on, with the level of the caller. What a query means and what bounds it is
 * for the data source and its adapter; the results are not stored.
 */
public class RunSparqlQueryService implements RunSparqlQueryUseCase {

  private final QueryRepository queries;
  private final GetAccessLevelUseCase levels;

  public RunSparqlQueryService(QueryRepository queries, GetAccessLevelUseCase levels) {
    this.queries = Objects.requireNonNull(queries, "queries");
    this.levels = Objects.requireNonNull(levels, "levels");
  }

  @Override
  public PreparedQuery prepare(UserContext userContext, String endpoint, SparqlQuery query) {
    return queries.prepare(levels.getAccessLevel(userContext, endpoint), endpoint, query);
  }
}
