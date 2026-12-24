package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestTrace;
import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceFailedException;
import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceTimeoutException;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers every failure as {@code application/problem+json} (ADR 0016).
 *
 * <p>The answer holds only text of SPieGeL's own, never the message of an exception that it did not
 * write for the client. What went wrong is in the log, under the identifier in {@code instance}.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ProblemHandler {

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(ProblemException e, HttpServletRequest request) {
    HttpHeaders headers = new HttpHeaders();
    if (e.dependsOnAccept()) {
      headers.setVary(List.of(HttpHeaders.ACCEPT));
    }
    return answer(e.type(), e.getMessage(), headers, request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(ResourceNotFoundException e, HttpServletRequest request) {
    return answer(ProblemType.NOT_FOUND, request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(DataSourceFailedException e, HttpServletRequest request) {
    RequestTrace.of(request).setReason(e.getMessage());
    return answer(ProblemType.SOURCE_ERROR, request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(DataSourceTimeoutException e, HttpServletRequest request) {
    RequestTrace.of(request).setReason(e.getMessage());
    return answer(ProblemType.SOURCE_TIMEOUT, request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(
      HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
    HttpHeaders headers = new HttpHeaders();
    if (e.getSupportedMethods() != null) {
      List<String> allowed = new ArrayList<>(List.of(e.getSupportedMethods()));
      if (allowed.contains("GET") && !allowed.contains("HEAD")) {
        allowed.add("HEAD"); // Spring answers HEAD wherever it answers GET
      }
      headers.set(HttpHeaders.ALLOW, String.join(", ", allowed));
    }
    return answer(ProblemType.METHOD_NOT_ALLOWED, null, headers, request);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(Exception e, HttpServletRequest request) {
    if (e instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
      return answer(ProblemType.ofStatus(response.getStatusCode().value()), request);
    }
    RequestTrace.of(request).setFailure(e);
    return answer(ProblemType.INTERNAL_ERROR, request);
  }

  static ResponseEntity<ProblemDetail> answer(ProblemType type, HttpServletRequest request) {
    return answer(type, null, new HttpHeaders(), request);
  }

  private static ResponseEntity<ProblemDetail> answer(
      ProblemType type, String detail, HttpHeaders headers, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(type.status(), detail);
    problem.setType(type.uri());
    problem.setTitle(type.title());
    problem.setInstance(URI.create("urn:uuid:" + RequestTrace.of(request).id()));
    if (type.status().is5xxServerError()) {
      headers.setCacheControl(CacheControl.noStore());
    }
    // An explicit content type keeps Spring from negotiating the format of an error.
    headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    return ResponseEntity.status(type.status()).headers(headers).body(problem);
  }
}
