package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.CallerQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.QueryCheck.CheckedQuery;
import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.QueryForm;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException.Reason;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the queries of callers on one SPARQL endpoint, over the SPARQL 1.1 Protocol. They have
 * places of their own, so that they do not keep descriptions waiting.
 */
public class SparqlQueryRepository implements QueryRepository {

  private final SparqlClients clients;
  private final QueryPool pool;
  private final Map<String, CallerQueries> settings;
  private final Map<String, QueryCheck> checks = new HashMap<>();

  public SparqlQueryRepository(SparqlEndpointConfiguration configuration) {
    clients = new SparqlClients(configuration);
    pool = new QueryPool(configuration.name(), configuration.callerPool());
    settings = configuration.callerQueries();
    settings.forEach((endpoint, own) -> checks.put(endpoint, new QueryCheck(own.prefixes())));
  }

  @Override
  public PreparedQuery prepare(AccessLevel level, String endpoint, SparqlQuery query) {
    SparqlClient client = clients.at(level);
    CheckedQuery checked = checks.get(endpoint).check(query.text());
    List<Map.Entry<String, String>> parameters = new ArrayList<>();
    parameters.add(Map.entry("query", checked.text()));
    query.defaultGraphs().forEach(iri -> parameters.add(Map.entry("default-graph-uri", iri)));
    query.namedGraphs().forEach(iri -> parameters.add(Map.entry("named-graph-uri", iri)));
    ResultReader reader =
        new ResultReader(checked.form(), checked.prefixes(), settings.get(endpoint).maxResults());
    return new PreparedQuery() {

      @Override
      public QueryForm form() {
        return checked.form();
      }

      @Override
      public QueryResult run() {
        return SparqlQueryRepository.this.run(client, endpoint, parameters, reader);
      }
    };
  }

  private QueryResult run(
      SparqlClient client,
      String endpoint,
      List<Map.Entry<String, String>> parameters,
      ResultReader reader) {
    String purpose = "a query of endpoint '" + endpoint + "'";
    QueryResult[] result = new QueryResult[1];
    Runnable query =
        () ->
            client.run(
                purpose,
                parameters,
                reader.accept(),
                (headers, body) -> {
                  if (!reader.canRead(headers.contentType())) {
                    throw client.failed(purpose, "a content type that cannot be used");
                  }
                  result[0] = reader.read(headers, body);
                });
    try {
      pool.run(List.of(query), () -> false);
    } catch (RefusedQueryException e) {
      throw new InvalidQueryException(Reason.REFUSED_BY_SOURCE);
    }
    return result[0];
  }
}
