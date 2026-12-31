package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ErrorForm;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Gives an error the form that a description would have had. A format in the URL decides, or else
 * the negotiation of descriptions. A URL with two formats, or one that does not exist, names none.
 */
@Component
class NegotiatedErrorForm implements ErrorForm {

  @Override
  public Choice choose(HttpServletRequest request, TenantConfiguration tenant) {
    if (tenant != null && isForSparql(request, tenant)) {
      return new Choice(false, false);
    }
    Set<Format> named = named(request);
    if (named != null && named.size() == 1) {
      return new Choice(named.contains(Format.HTML), false);
    }
    List<Format> formats = tenant == null ? List.of(Format.values()) : Format.of(tenant);
    try {
      List<Format> accepted =
          new FormatNegotiation<>(formats)
              .accepted(Collections.list(request.getHeaders(HttpHeaders.ACCEPT)));
      return new Choice(accepted.getFirst() == Format.HTML, true);
    } catch (ProblemException e) {
      return new Choice(false, true); // no format is acceptable, or the header cannot be read
    }
  }

  /** Whether a request is for an endpoint that has no pages, and so none for its errors. */
  private static boolean isForSparql(HttpServletRequest request, TenantConfiguration tenant) {
    String path = RequestFilter.path(request);
    return tenant.endpoints().stream()
        .filter(EndpointConfiguration.Sparql.class::isInstance)
        .anyMatch(endpoint -> (tenant.match().pathPrefix() + endpoint.path()).equals(path));
  }

  /** The formats in the URL, or {@code null} if it names one that does not exist. */
  private static Set<Format> named(HttpServletRequest request) {
    Set<Format> named = EnumSet.noneOf(Format.class);
    String path = RequestFilter.path(request);
    Format suffix = path == null ? null : EndpointRoute.suffixOf(path);
    if (suffix != null) {
      named.add(suffix);
    }
    // Not with the parameters of the request, because the query string can be what is wrong
    List<String> values =
        UriComponentsBuilder.newInstance()
            .query(RequestFilter.query(request))
            .build()
            .getQueryParams()
            .getOrDefault(FormatNegotiation.PARAMETER, List.of());
    if (!values.isEmpty()) {
      Format parameter = Format.ofExtension(values.getFirst());
      if (parameter == null) {
        return null;
      }
      named.add(parameter);
    }
    return named;
  }
}
