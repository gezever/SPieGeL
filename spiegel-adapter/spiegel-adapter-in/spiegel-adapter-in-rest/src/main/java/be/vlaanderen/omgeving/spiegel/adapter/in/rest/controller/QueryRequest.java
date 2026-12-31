package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException.Reason;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/** Reads the query from a request, in each of the three ways of the SPARQL 1.1 Protocol. */
final class QueryRequest {

  private static final List<String> METHODS = List.of("GET", "HEAD", "POST");
  private static final String QUERY = "query";
  private static final String UPDATE = "update";
  private static final MediaType SPARQL_QUERY =
      MediaType.parseMediaType("application/sparql-query");
  private static final MediaType SPARQL_UPDATE =
      MediaType.parseMediaType("application/sparql-update");

  /** Far more than the highest number of characters that the check allows. */
  private static final int MAX_BYTES = 1024 * 1024;

  private QueryRequest() {}

  /**
   * @return the query, or empty for a {@code GET} without one
   * @throws ProblemException if the request does not follow the protocol
   * @throws InvalidQueryException if it holds an update, or far too much text
   */
  static Optional<SparqlQuery> read(HttpServletRequest request)
      throws HttpRequestMethodNotSupportedException,
          HttpMediaTypeNotSupportedException,
          IOException {
    if (!METHODS.contains(request.getMethod())) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), METHODS);
    }
    boolean isPost = "POST".equals(request.getMethod());
    boolean isBody = isPost && isBody(request);
    List<String> queries = parameters(request, QUERY);
    if (queries.isEmpty() && !isBody && !parameters(request, UPDATE).isEmpty()) {
      throw new InvalidQueryException(Reason.UPDATE);
    }
    if (queries.size() + (isBody ? 1 : 0) > 1) {
      throw invalid("There is more than one query.");
    }
    if (queries.isEmpty() && isPost && !isBody) {
      throw invalid("There is no query.");
    }
    if (queries.isEmpty() && !isBody) {
      return Optional.empty();
    }
    return Optional.of(
        new SparqlQuery(
            isBody ? body(request) : queries.getFirst(),
            parameters(request, "default-graph-uri"),
            parameters(request, "named-graph-uri")));
  }

  /** Whether the body of a {@code POST} is the query itself, and not a form. */
  private static boolean isBody(HttpServletRequest request)
      throws HttpMediaTypeNotSupportedException {
    List<MediaType> supported = List.of(MediaType.APPLICATION_FORM_URLENCODED, SPARQL_QUERY);
    MediaType type;
    try {
      type = MediaType.parseMediaType(String.valueOf(request.getHeader(HttpHeaders.CONTENT_TYPE)));
    } catch (InvalidMediaTypeException e) {
      throw new HttpMediaTypeNotSupportedException("Unknown type", supported);
    }
    if (type.equalsTypeAndSubtype(SPARQL_UPDATE)) {
      throw new InvalidQueryException(Reason.UPDATE);
    }
    if (type.equalsTypeAndSubtype(SPARQL_QUERY)) {
      return true;
    }
    if (type.equalsTypeAndSubtype(MediaType.APPLICATION_FORM_URLENCODED)) {
      return false;
    }
    throw new HttpMediaTypeNotSupportedException(type, supported);
  }

  /** The values of a parameter in the URL and the form together. */
  private static List<String> parameters(HttpServletRequest request, String name) {
    try {
      String[] values = request.getParameterValues(name);
      return values == null ? List.of() : List.of(values);
    } catch (InvalidParameterException e) {
      if (e.getErrorCode() == HttpStatus.CONTENT_TOO_LARGE.value()) {
        throw new InvalidQueryException(Reason.TOO_LONG);
      }
      throw invalid("The parameters cannot be read.");
    } catch (IllegalStateException e) {
      throw invalid("The parameters cannot be read.");
    }
  }

  private static String body(HttpServletRequest request) throws IOException {
    byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
    if (body.length > MAX_BYTES) {
      throw new InvalidQueryException(Reason.TOO_LONG);
    }
    try {
      return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
    } catch (CharacterCodingException e) {
      throw invalid("The query is not in UTF-8.");
    }
  }

  private static ProblemException invalid(String detail) {
    return new ProblemException(ProblemType.INVALID_REQUEST, detail);
  }
}
