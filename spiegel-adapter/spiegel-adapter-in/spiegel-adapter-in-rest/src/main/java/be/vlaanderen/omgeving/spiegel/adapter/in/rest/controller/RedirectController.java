package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RedirectEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.TenantResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Redirects with {@code 303 See Other}, without consulting any data (FR-URI-02). */
public final class RedirectController extends EndpointController {

  private final RedirectEndpoint endpoint;

  public RedirectController(
      TenantResolver tenants, TenantConfiguration tenant, RedirectEndpoint endpoint) {
    super(tenants, tenant, endpoint);
    this.endpoint = endpoint;
  }

  @Override
  ResponseEntity<byte[]> answer(HttpServletRequest request, PathMatch match) {
    String location = endpoint.location().expand(match.variables());
    String suffix = match.suffix() == null ? "" : match.suffix().suffix();
    return ResponseEntity.status(HttpStatus.SEE_OTHER)
        .header(HttpHeaders.LOCATION, carryOver(location, suffix, request.getQueryString()))
        .build();
  }

  /** Adds a suffix to the path of a location, and a query string to its query. */
  static String carryOver(String location, String suffix, String query) {
    int fragmentStart = location.indexOf('#');
    String fragment = fragmentStart < 0 ? "" : location.substring(fragmentStart);
    String rest = fragmentStart < 0 ? location : location.substring(0, fragmentStart);
    int queryStart = rest.indexOf('?');
    String ownQuery = queryStart < 0 ? "" : rest.substring(queryStart);
    String path = queryStart < 0 ? rest : rest.substring(0, queryStart);
    String carriedQuery = query == null ? "" : (ownQuery.isEmpty() ? "?" : "&") + query;
    return path + suffix + ownQuery + carriedQuery + fragment;
  }
}
