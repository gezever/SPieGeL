package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Caller;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

/**
 * Turns every exception into a problem (RFC 9457, ADR 0016), or into a page for a client that would
 * have got one. It sets the media type itself, so that Spring does not negotiate the format of an
 * error. The body says nothing of an exception, except the detail of a {@link ProblemException}.
 */
@RestControllerAdvice
class ProblemHandler {

  private final RestAdapterConfiguration configuration;
  private final ErrorPages pages;

  ProblemHandler(RestAdapterConfiguration configuration, ErrorPages pages) {
    this.configuration = configuration;
    this.pages = pages;
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(
      HttpRequestMethodNotSupportedException exception, HttpServletRequest request) {
    String[] allowed = exception.getSupportedMethods();
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.ALLOW, allowed == null ? "" : String.join(", ", allowed));
    return answer(ProblemType.METHOD_NOT_ALLOWED, null, null, headers, request);
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(ProblemException exception, HttpServletRequest request) {
    HttpHeaders headers = new HttpHeaders();
    if (!exception.isCacheable()) {
      headers.setCacheControl(CacheControl.noStore());
    }
    if (exception.challenge() != null) {
      headers.set(HttpHeaders.WWW_AUTHENTICATE, exception.challenge());
    }
    if (exception.variesOnAccept()) {
      headers.set(HttpHeaders.VARY, HttpHeaders.ACCEPT);
    }
    return answer(exception.type(), exception.getMessage(), null, headers, request);
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(SourceOverloadedException exception, HttpServletRequest request) {
    RequestFilter.logFailure(request, exception);
    return retryAfter(exception.retryAfter(), ProblemType.OVERLOADED, request);
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(RetryLaterException exception, HttpServletRequest request) {
    if (exception.type().status().is5xxServerError()) {
      RequestFilter.logFailure(request, exception);
    }
    return retryAfter(exception.retryAfter(), exception.type(), request);
  }

  /** Says what is wrong with a query, and where, but never quotes it. */
  @ExceptionHandler
  ResponseEntity<Object> handle(InvalidQueryException exception, HttpServletRequest request) {
    String detail =
        switch (exception.reason()) {
          case TOO_LONG -> "The query is too long.";
          case TOO_DEEP -> "The query is nested too deeply.";
          case SYNTAX -> "The query is not valid SPARQL 1.1.";
          case UNKNOWN_PREFIX -> "The query uses a prefix that it does not declare.";
          case UPDATE -> "Only queries are allowed, and no updates.";
          case SERVICE -> "SERVICE is not allowed.";
          case REFUSED_BY_SOURCE -> "The data source cannot run this query.";
        };
    ProblemDetail problem = body(ProblemType.INVALID_QUERY, detail, request);
    exception.line().ifPresent(line -> problem.setProperty("line", line));
    exception.column().ifPresent(column -> problem.setProperty("column", column));
    return ResponseEntity.badRequest()
        .cacheControl(Caller.of(request).own(CacheControl.empty()))
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  private ResponseEntity<Object> retryAfter(
      Duration wait, ProblemType type, HttpServletRequest request) {
    // In whole seconds, rounded up
    long seconds = wait.plusNanos(999_999_999).toSeconds();
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
    return answer(type, null, seconds, headers, request);
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(ResourceNotFoundException exception, HttpServletRequest request) {
    RequestFilter.logCache(request, exception.isFromCache());
    return answer(ProblemType.NOT_FOUND, request);
  }

  @ExceptionHandler
  ResponseEntity<Object> handle(Exception exception, HttpServletRequest request) {
    ProblemType type =
        switch (exception) {
          case SourceTimeoutException e -> ProblemType.SOURCE_TIMEOUT;
          case SourceFailedException e -> ProblemType.SOURCE_ERROR;
          case ErrorResponse response -> ProblemType.of(response.getStatusCode().value());
          default -> ProblemType.INTERNAL_ERROR;
        };
    if (type.status().is5xxServerError()) {
      RequestFilter.logFailure(request, exception);
    }
    return answer(type, request);
  }

  /** The client has gone while its response was being sent, so there is nobody to answer. */
  @ExceptionHandler
  void handle(AsyncRequestNotUsableException exception) {}

  ResponseEntity<Object> answer(ProblemType type, HttpServletRequest request) {
    return answer(type, null, null, new HttpHeaders(), request);
  }

  /**
   * @param detail what the client can do about it, or {@code null}. A page does not show it,
   *     because it is in English and about parameters
   * @param seconds after how many seconds the client can try again, or {@code null}
   * @param headers the headers for this error, which win over those for its type
   */
  private ResponseEntity<Object> answer(
      ProblemType type,
      String detail,
      Long seconds,
      HttpHeaders headers,
      HttpServletRequest request) {
    ErrorPages.Answer answer = pages.answer(type, seconds, request);
    HttpHeaders all = new HttpHeaders();
    all.setCacheControl(cacheControl(type, answer.page() != null, request));
    // One by one, so that a header such as Vary is not there twice
    answer.headers().forEach(all::put);
    headers.forEach(all::put);
    return ResponseEntity.status(type.status())
        .headers(all)
        .body(answer.page() != null ? answer.page() : body(type, detail, request));
  }

  private CacheControl cacheControl(ProblemType type, boolean isPage, HttpServletRequest request) {
    if (type.status().is5xxServerError()
        || type == ProblemType.RATE_LIMITED
        || type == ProblemType.INVALID_TOKEN) {
      return CacheControl.noStore();
    }
    if (type == ProblemType.NOT_FOUND) {
      // The same for every cause, so that it does not show why nothing was found (NFR-SEC-07)
      Duration maxAge =
          pages
              .tenant(request)
              .map(tenant -> isPage ? tenant.maxAgeOfPages() : tenant.maxAge())
              .orElse(configuration.maxAge());
      return Caller.of(request).shared(CacheControl.maxAge(maxAge));
    }
    return Caller.of(request).own(CacheControl.empty());
  }

  private static ProblemDetail body(ProblemType type, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatus(type.status());
    problem.setType(type.uri());
    problem.setTitle(type.title());
    problem.setDetail(detail);
    problem.setInstance(URI.create(RequestFilter.identifier(request)));
    return problem;
  }
}
