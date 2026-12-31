package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Sparql;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.io.IOException;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Answers the queries that callers send to a SPARQL endpoint. {@link EndpointRegistrar} creates and
 * registers it.
 *
 * <p>A response only begins when the whole result is there, up to the limits. A data source that
 * fails halfway thus still gives an error, and never a part with status {@code 200}.
 */
final class SparqlController implements EndpointController {

  private final EndpointRoute route;
  private final Sparql endpoint;
  private final RunSparqlQueryUseCase runQuery;
  private final LargeResponses largeResponses;

  SparqlController(
      EndpointRoute route,
      Sparql endpoint,
      RunSparqlQueryUseCase runQuery,
      LargeResponses largeResponses) {
    this.route = route;
    this.endpoint = endpoint;
    this.runQuery = runQuery;
    this.largeResponses = largeResponses;
  }

  @Override
  public EndpointRoute route() {
    return route;
  }

  @Override
  public RateLimitPort.Kind kind() {
    return RateLimitPort.Kind.DOCUMENT;
  }

  public ResponseEntity<byte[]> query(ServletWebRequest request)
      throws HttpRequestMethodNotSupportedException,
          HttpMediaTypeNotSupportedException,
          IOException {
    SparqlQuery query =
        QueryRequest.read(request.getRequest())
            .orElseThrow(
                () -> new ProblemException(ProblemType.INVALID_REQUEST, "There is no query."));
    PreparedQuery prepared = runQuery.prepare(UserContext.ANONYMOUS, endpoint.key(), query);
    // Before the data source is asked, because without an acceptable format there is no answer
    List<ResultFormat> acceptable =
        new FormatNegotiation<>(ResultFormat.of(prepared.form())).choose(request);
    boolean negotiated = FormatNegotiation.parameter(request) == null;

    QueryResult result = prepared.run();
    for (ResultFormat format : acceptable) {
      byte[] body = ResultWriter.write(result, format);
      if (body != null) {
        largeResponses.hold(request.getRequest(), body);
        return response(result, negotiated, format.contentType(), format.extension()).body(body);
      }
    }
    ProblemException problem =
        new ProblemException(
            ProblemType.NOT_ACCEPTABLE, "The result cannot be expressed in this format.");
    throw negotiated ? problem.varyingOnAccept() : problem;
  }

  private ResponseEntity.BodyBuilder response(
      QueryResult result, boolean negotiated, MediaType contentType, String extension) {
    String path = endpoint.path().toString();
    String fileName = path.substring(path.lastIndexOf('/') + 1) + "." + extension;
    ResponseEntity.BodyBuilder response =
        ResponseEntity.ok()
            .contentType(contentType)
            .cacheControl(CacheControl.noCache())
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(fileName).build().toString());
    if (negotiated) {
      response.varyBy(HttpHeaders.ACCEPT);
    }
    if (!result.complete()) {
      response.header(HttpHeaders.LINK, "<%s>; rel=\"type\"".formatted(QueryResult.INCOMPLETE));
    }
    return response;
  }
}
