package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Caller;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Sparql;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.KeyedHash;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Triples;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Answers the queries that callers send to a SPARQL endpoint, and says what it can do in the answer
 * to a {@code GET} without a query. {@link EndpointRegistrar} creates and registers it.
 *
 * <p>A response only begins when the whole result is there, up to the limits. A data source that
 * fails halfway thus still gives an error, and never a part with status {@code 200}.
 */
final class SparqlController implements EndpointController {

  private final EndpointRoute route;
  private final Sparql endpoint;
  private final RunSparqlQueryUseCase runQuery;
  private final GraphWriter graphs;
  private final RunningQueries running;
  private final KeyedHash hashes;
  private final LargeResponses largeResponses;
  private final List<Format> graphFormats;
  private final QueryResult description;

  SparqlController(
      EndpointRoute route,
      Sparql endpoint,
      RunSparqlQueryUseCase runQuery,
      GraphWriter graphs,
      RunningQueries running,
      KeyedHash hashes,
      LargeResponses largeResponses) {
    this.route = route;
    this.endpoint = endpoint;
    this.runQuery = runQuery;
    this.graphs = graphs;
    this.running = running;
    this.hashes = hashes;
    this.largeResponses = largeResponses;
    this.graphFormats =
        Format.of(route.tenant()).stream().filter(format -> format != Format.HTML).toList();
    this.description =
        new Triples(
            ServiceDescription.of(
                route.tenant().base().toString() + endpoint.path(), endpoint, graphFormats),
            true);
  }

  @Override
  public EndpointRoute route() {
    return route;
  }

  @Override
  public String key() {
    return endpoint.key();
  }

  @Override
  public RateLimitPort.Kind kind() {
    return RateLimitPort.Kind.SPARQL;
  }

  public ResponseEntity<byte[]> query(ServletWebRequest request)
      throws HttpRequestMethodNotSupportedException,
          HttpMediaTypeNotSupportedException,
          IOException {
    // First, because it tells a form that is too large from one that cannot be read
    Optional<SparqlQuery> query = QueryRequest.read(request.getRequest());
    boolean negotiated = FormatNegotiation.parameter(request) == null;
    if (query.isEmpty()) {
      return answer(request, () -> description, negotiated, graphFormats);
    }
    PreparedQuery prepared = prepare(request, query.get());
    return answer(
        request,
        () -> run(request, prepared),
        negotiated,
        prepared.form().hasGraph() ? graphFormats : ResultFormat.of(prepared.form()));
  }

  private PreparedQuery prepare(ServletWebRequest request, SparqlQuery query) {
    RequestFilter.addToLog(request.getRequest(), "spiegel.query_hash", hashes.hash(query.text()));
    PreparedQuery prepared =
        runQuery.prepare(Caller.of(request.getRequest()).user(), endpoint.key(), query);
    RequestFilter.addToLog(
        request.getRequest(),
        "spiegel.query_form",
        prepared.form().name().toLowerCase(Locale.ROOT));
    return prepared;
  }

  private QueryResult run(ServletWebRequest request, PreparedQuery query) {
    QueryResult result =
        running.run(
            Caller.of(request.getRequest()).client(),
            route.tenant().name(),
            endpoint.maxConcurrent(),
            query::run);
    RequestFilter.addToLog(request.getRequest(), "spiegel.results", result.size());
    return result;
  }

  private ResponseEntity<byte[]> answer(
      ServletWebRequest request,
      Supplier<QueryResult> query,
      boolean negotiated,
      List<? extends NegotiableFormat> formats) {
    // Before the data source is asked, because without an acceptable format there is no answer
    List<? extends NegotiableFormat> acceptable = new FormatNegotiation<>(formats).choose(request);
    QueryResult result = query.get();
    for (NegotiableFormat format : acceptable) {
      byte[] body = write(result, format);
      if (body != null) {
        largeResponses.hold(request.getRequest(), body);
        return response(Caller.of(request.getRequest()), result, negotiated, format).body(body);
      }
    }
    ProblemException problem =
        new ProblemException(
            ProblemType.NOT_ACCEPTABLE, "The result cannot be expressed in this format.");
    throw negotiated ? problem.varyingOnAccept() : problem;
  }

  /** The result in a format, or {@code null} if that format cannot express it. */
  private byte[] write(QueryResult result, NegotiableFormat format) {
    return switch (format) {
      case ResultFormat table -> ResultWriter.write(result, table);
      case Format graph -> writeGraph(((Triples) result).graph(), graph);
    };
  }

  /**
   * In JSON-LD, each subject with an IRI is an object of its own, to which the others refer. Unlike
   * a description, a result is about no subject more than another.
   */
  private byte[] writeGraph(Graph graph, Format format) {
    List<String> subjects =
        format.isJsonLd()
            ? graph.stream()
                .map(Triple::getSubject)
                .filter(Node::isURI)
                .map(Node::getURI)
                .distinct()
                .sorted()
                .toList()
            : List.of();
    return graphs.write(graph, subjects, null, format);
  }

  private ResponseEntity.BodyBuilder response(
      Caller caller, QueryResult result, boolean negotiated, NegotiableFormat format) {
    String path = endpoint.path().toString();
    String fileName = path.substring(path.lastIndexOf('/') + 1) + "." + format.extension();
    ResponseEntity.BodyBuilder response =
        ResponseEntity.ok()
            .contentType(format.contentType())
            .cacheControl(caller.own(CacheControl.noCache()))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(fileName).build().toString());
    if (negotiated) {
      response.varyBy(HttpHeaders.ACCEPT);
    }
    if (format instanceof Format graph) {
      graphs.addContextLink(response, graph);
    }
    if (!result.complete()) {
      response.header(HttpHeaders.LINK, "<%s>; rel=\"type\"".formatted(QueryResult.INCOMPLETE));
    }
    return response;
  }
}
