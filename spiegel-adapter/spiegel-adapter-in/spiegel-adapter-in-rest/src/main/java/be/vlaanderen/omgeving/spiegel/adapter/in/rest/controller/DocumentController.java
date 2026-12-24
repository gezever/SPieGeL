package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.DocumentEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.TenantResolver;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.DescriptionWriter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfContentNegotiationStrategy;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfFormat;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Describes a resource in the RDF format that the client prefers.
 *
 * <p>The description is written to memory before the response is built, because some descriptions
 * cannot be written as RDF/XML, which shows only while writing (ADR 0030, as amended).
 */
public final class DocumentController extends EndpointController {

  /** Phase 1 has no authentication, so every caller is anonymous. */
  private static final UserContext ANONYMOUS = new UserContext("anonymous", Set.of());

  private final RdfContentNegotiationStrategy negotiation = new RdfContentNegotiationStrategy();
  private final DescriptionWriter writer = new DescriptionWriter();
  private final TenantConfiguration tenant;
  private final DocumentEndpoint endpoint;
  private final GetResourceUseCase getResource;

  public DocumentController(
      TenantResolver tenants,
      TenantConfiguration tenant,
      DocumentEndpoint endpoint,
      GetResourceUseCase getResource) {
    super(tenants, tenant, endpoint);
    this.tenant = tenant;
    this.endpoint = endpoint;
    this.getResource = getResource;
  }

  /**
   * The formats that a request accepts, the best one first.
   *
   * @param negotiated whether they come from {@code Accept}, not from the URL
   */
  private record Acceptable(List<RdfFormat> formats, boolean negotiated) {}

  @Override
  ResponseEntity<byte[]> answer(HttpServletRequest request, PathMatch match) {
    // The format comes first: an unacceptable request needs no query.
    Acceptable acceptable = acceptable(new ServletWebRequest(request), match.suffix());
    String document = tenant.base() + match.path();
    Graph description =
        getResource.getResourceDescription(
            ANONYMOUS, resource(match, document), endpoint.defaultProfile());

    for (RdfFormat format : acceptable.formats()) {
      Optional<byte[]> body = writer.write(description, format);
      if (body.isPresent()) {
        return ResponseEntity.ok()
            .headers(headers(document, format, acceptable.negotiated()))
            .body(body.get());
      }
    }
    String detail = "The description cannot be expressed in RDF/XML.";
    throw acceptable.negotiated()
        ? ProblemException.notAcceptableByHeader(detail)
        : new ProblemException(ProblemType.NOT_ACCEPTABLE, detail);
  }

  private Acceptable acceptable(NativeWebRequest request, RdfFormat suffix) {
    List<String> asked = negotiation.formatParameter(request);
    if (suffix != null) {
      if (!asked.stream().allMatch(suffix.extension()::equals)) {
        throw new ProblemException(
            ProblemType.INVALID_REQUEST, "The format suffix and _format disagree.");
      }
      return new Acceptable(List.of(suffix), false);
    }
    List<RdfFormat> formats =
        negotiation.resolveMediaTypes(request).stream()
            .map(mediaType -> RdfFormat.ofMediaType(mediaType).orElseThrow())
            .toList();
    return new Acceptable(formats, asked.isEmpty());
  }

  private SpResource resource(PathMatch match, String document) {
    ResourceUri uri = ResourceUri.split(endpoint.resource().expand(match.variables()));
    return new SpResource(
        uri.namespace(),
        uri.pad(),
        uri.localid(),
        document,
        false,
        match.variables(),
        endpoint.key());
  }

  private static HttpHeaders headers(String document, RdfFormat format, boolean negotiated) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(format.mediaType());
    for (RdfFormat alternate : RdfFormat.values()) {
      headers.add(
          HttpHeaders.LINK,
          "<%s>; rel=\"alternate\"; type=\"%s\""
              .formatted(document + alternate.suffix(), alternate.mediaType()));
    }
    if (negotiated) {
      headers.setVary(List.of(HttpHeaders.ACCEPT));
      headers.set(HttpHeaders.CONTENT_LOCATION, document + format.suffix());
    }
    return headers;
  }
}
