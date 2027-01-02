package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * Answers requests that Tomcat refuses before they reach SPieGeL, such as one with an invalid
 * percent-encoding. It takes the place of Tomcat's HTML page.
 */
class ProblemErrorReportValve extends ErrorReportValve {

  /** Asked for only when it is needed, because Tomcat starts before the pages can be made. */
  private final ObjectProvider<ErrorPages> pages;

  ProblemErrorReportValve(ObjectProvider<ErrorPages> pages) {
    this.pages = pages;
  }

  @Override
  protected void report(Request request, Response response, Throwable throwable) {
    if (response.getStatus() < 400
        || response.getContentWritten() > 0
        || !response.setErrorReported()) {
      return;
    }
    ProblemType type = ProblemType.of(response.getStatus());
    RequestFilter.logRefused(
        request,
        type.status().value(),
        System.nanoTime() - request.getCoyoteRequest().getStartTimeNanos());
    // Without any header, Tomcat did not get as far as Accept
    ErrorPages.Answer answer =
        request.getCoyoteRequest().getMimeHeaders().size() == 0
            ? null
            : pages.getObject().answer(type, null, request);
    byte[] body = answer != null && answer.page() != null ? answer.page() : json(type, request);
    try {
      response.setStatus(type.status().value());
      response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
      if (answer != null) {
        answer.headers().forEach((name, values) -> response.setHeader(name, values.getFirst()));
      }
      RequestFilter.setHeaders(
          response, answer == null ? null : pages.getObject().tenant(request).orElse(null));
      if (type.status().is5xxServerError()) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
      }
      response.setContentLength(body.length);
      response.getOutputStream().write(body);
      response.finishResponse();
    } catch (IOException | IllegalStateException e) {
      // The client is gone or the response has started: there is nothing left to answer.
    }
  }

  private static byte[] json(ProblemType type, Request request) {
    return """
        {"type":"%s","title":"%s","status":%d,"instance":"%s"}"""
        .formatted(
            type.uri(), type.title(), type.status().value(), RequestFilter.identifier(request))
        .getBytes(StandardCharsets.UTF_8);
  }
}
