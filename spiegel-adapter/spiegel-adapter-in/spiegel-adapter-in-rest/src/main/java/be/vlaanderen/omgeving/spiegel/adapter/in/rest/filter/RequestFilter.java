package be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfContentNegotiationStrategy;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an identifier, sets the CORS headers of every response, and writes the one
 * log entry of the request.
 *
 * <p>Spring's CORS support only answers requests with an {@code Origin} header. Public data is open
 * to every script (NFR-OPEN-01), and a response in a shared cache has to work for the next client
 * too.
 *
 * <p>The log entry holds no personal data (ADR 0018): no address, no caller, and of the query
 * string only the names of the parameters and the value of {@code _format}.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestFilter extends OncePerRequestFilter {

  private static final String EXPOSED_HEADERS =
      String.join(", ", HttpHeaders.LINK, HttpHeaders.LOCATION, HttpHeaders.CONTENT_LOCATION);

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (RequestTrace.isPresent(request)) { // the container's error page, after the request itself
      chain.doFilter(request, response);
      return;
    }
    long start = System.nanoTime();
    RequestTrace trace = RequestTrace.of(request);
    response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
    response.setHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, EXPOSED_HEADERS);
    try {
      chain.doFilter(request, response);
    } finally {
      write(request, response.getStatus(), trace, (System.nanoTime() - start) / 1_000_000);
    }
  }

  /** The container finds some errors before any filter runs; only its error page passes here. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  private static void write(
      HttpServletRequest request, int status, RequestTrace trace, long duration) {
    LoggingEventBuilder entry =
        log.atLevel(status >= 500 ? Level.ERROR : Level.INFO)
            .addKeyValue("request", trace.id())
            .addKeyValue("method", request.getMethod())
            .addKeyValue("path", request.getRequestURI())
            .addKeyValue("status", status)
            .addKeyValue("duration_ms", duration);
    if (request.getQueryString() != null) {
      entry = entry.addKeyValue("query", withoutValues(request.getQueryString()));
    }
    if (trace.endpoint() != null) {
      entry = entry.addKeyValue("endpoint", trace.endpoint());
    }
    if (trace.reason() != null) {
      entry = entry.addKeyValue("reason", trace.reason());
    }
    if (trace.failure() != null) {
      entry = entry.setCause(trace.failure());
    }
    entry.log("Request answered");
  }

  /** Keeps the names of the parameters, and the value of {@code _format} only. */
  static String withoutValues(String query) {
    return Arrays.stream(query.split("&"))
        .map(
            parameter -> {
              String name = parameter.split("=", 2)[0];
              return name.equals(RdfContentNegotiationStrategy.FORMAT_PARAMETER) ? parameter : name;
            })
        .collect(Collectors.joining("&"));
  }
}
