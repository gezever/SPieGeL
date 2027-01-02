package be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.TenantFinder;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Does what every request needs: gives it an identifier, opens the response to scripts of other
 * sites (NFR-OPEN-01) and writes one log entry. Spring's own CORS support only answers requests
 * that have an {@code Origin} header, so that a cache could keep a response without the headers.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestFilter extends OncePerRequestFilter {

  private static final String IDENTIFIER = RequestFilter.class.getName() + ".identifier";
  private static final String REFUSED_BECAUSE = "spiegel.refused_because";
  private static final String FAILURE = RequestFilter.class.getName() + ".failure";
  private static final String FIELDS = RequestFilter.class.getName() + ".fields";

  /** The headers that scripts of other sites can read, next to those that they always can. */
  private static final String EXPOSED = "Link, Location, Content-Location, ETag, Retry-After";

  /** Stands in the log for the name of a parameter that SPieGeL does not know. */
  private static final String UNKNOWN = "*";

  /**
   * The query parameters whose name may be logged, next to those of {@link #LOGGED_VALUES}. Any
   * other name can be a part of a value, such as a query with an ampersand that is not encoded.
   */
  private static final Set<String> LOGGED_NAMES =
      Set.of("query", "update", "default-graph-uri", "named-graph-uri");

  /** The query parameters whose value may be logged (ADR 0018). */
  private static final Set<String> LOGGED_VALUES =
      Set.of("_format", "_profile", "_page", "_property", "_inverse");

  private final TenantFinder tenants;

  RequestFilter(TenantFinder tenants) {
    this.tenants = tenants;
  }

  /**
   * Sets what every response has, whatever comes of it: the headers that let scripts of other sites
   * read it, and that it depends on who the caller is, if that can be so.
   *
   * @param tenant the tenant of the request, or {@code null} if there is none
   */
  public static void setHeaders(HttpServletResponse response, TenantConfiguration tenant) {
    boolean hasAccess = tenant != null && tenant.hasAccess();
    response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
    response.setHeader(
        HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
        hasAccess ? EXPOSED + ", " + HttpHeaders.WWW_AUTHENTICATE : EXPOSED);
    if (hasAccess && !response.getHeaders(HttpHeaders.VARY).contains(HttpHeaders.AUTHORIZATION)) {
      response.addHeader(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION);
    }
  }

  /** The identifier of a request, as a {@code urn:uuid:} URI. It is also in the log. */
  public static String identifier(HttpServletRequest request) {
    if (request.getAttribute(IDENTIFIER) == null) {
      request.setAttribute(IDENTIFIER, "urn:uuid:" + UUID.randomUUID());
    }
    return (String) request.getAttribute(IDENTIFIER);
  }

  /** Adds the cause of an unexpected failure to the log entry of a request. */
  public static void logFailure(HttpServletRequest request, Throwable failure) {
    request.setAttribute(FAILURE, failure);
  }

  /** Adds a field to the log entry of a request. Its value never shows what the client sent. */
  public static void addToLog(HttpServletRequest request, String key, Object value) {
    if (request.getAttribute(FIELDS) == null) {
      request.setAttribute(FIELDS, new LinkedHashMap<String, Object>());
    }
    fields(request).put(key, value);
  }

  /**
   * Says in the log entry of a request why its token was not accepted. The entry is then never an
   * error, whatever the status, because anybody can send such a token.
   *
   * @param reason what is wrong, without anything that the token holds
   */
  public static void logRefusedToken(HttpServletRequest request, String reason) {
    addToLog(request, REFUSED_BECAUSE, reason);
  }

  /** Says in the log entry of a request whether its answer came from the cache. */
  public static void logCache(HttpServletRequest request, boolean hit) {
    addToLog(request, "spiegel.cache_hit", hit);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> fields(HttpServletRequest request) {
    Object fields = request.getAttribute(FIELDS);
    return fields == null ? Map.of() : (Map<String, Object>) fields;
  }

  /** Writes the log entry of a request that was refused before it reached this filter. */
  public static void logRefused(HttpServletRequest request, int status, long nanoseconds) {
    if (request.getAttribute(IDENTIFIER) == null) {
      log(request, status, nanoseconds);
    }
  }

  /** An error outside the filters, such as a method that Tomcat refuses, only arrives here. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  /** The error of a request that has been through this filter is already in the log. */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return request.getAttribute(IDENTIFIER) != null;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long start = System.nanoTime();
    TenantConfiguration tenant = tenants.find(request).orElse(null);
    setHeaders(response, tenant);
    boolean answered = false;
    try {
      if (CorsUtils.isPreFlightRequest(request)) {
        response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET, HEAD, POST");
        // Browsers do not count this one under "*"
        response.setHeader(
            HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
            tenant != null && tenant.hasAccess() ? "*, " + HttpHeaders.AUTHORIZATION : "*");
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
      } else {
        chain.doFilter(request, response);
      }
      answered = true;
    } finally {
      log(request, answered ? response.getStatus() : 500, System.nanoTime() - start);
    }
  }

  /** The fields have the names of the Elastic Common Schema. They hold no address (ADR 0018). */
  private static void log(HttpServletRequest request, int status, long nanoseconds) {
    // A refused request can hold anything, also characters that forge a log entry
    String url = loggedUrl(request).replaceAll("[^\\x21-\\x7e]", "?");
    String method = sent(request, RequestDispatcher.ERROR_METHOD, request.getMethod());
    boolean refused = fields(request).containsKey(REFUSED_BECAUSE);
    LoggingEventBuilder entry = log.atLevel(status >= 500 && !refused ? Level.ERROR : Level.INFO);
    fields(request).forEach(entry::addKeyValue);
    entry
        .addKeyValue("http.request.id", identifier(request))
        .addKeyValue("http.request.method", method)
        .addKeyValue("url.original", url)
        .addKeyValue("http.response.status_code", status)
        .addKeyValue("event.duration", nanoseconds)
        .setCause(refused ? null : (Throwable) request.getAttribute(FAILURE))
        .log(
            "{} {} {} {} ms {}",
            method,
            url,
            status,
            TimeUnit.NANOSECONDS.toMillis(nanoseconds),
            identifier(request));
  }

  /** The path that the client sent, also if the request is now on its way to the error page. */
  public static String path(HttpServletRequest request) {
    return sent(request, RequestDispatcher.ERROR_REQUEST_URI, request.getRequestURI());
  }

  /** The query string that the client sent, or {@code null}, also on the way to the error page. */
  public static String query(HttpServletRequest request) {
    return sent(request, RequestDispatcher.ERROR_QUERY_STRING, request.getQueryString());
  }

  private static String loggedUrl(HttpServletRequest request) {
    String path = path(request);
    String query = query(request);
    if (query == null) {
      return String.valueOf(path);
    }
    return Arrays.stream(query.split("&"))
        .map(
            parameter -> {
              String name = parameter.split("=", 2)[0];
              if (LOGGED_VALUES.contains(name)) {
                return parameter;
              }
              return LOGGED_NAMES.contains(name) ? name : UNKNOWN;
            })
        .collect(Collectors.joining("&", path + "?", ""));
  }

  /** What the client sent, also if the request is now on its way to the error page. */
  private static String sent(HttpServletRequest request, String attribute, String current) {
    return request.getDispatcherType() == DispatcherType.ERROR
        ? (String) request.getAttribute(attribute)
        : current;
  }
}
