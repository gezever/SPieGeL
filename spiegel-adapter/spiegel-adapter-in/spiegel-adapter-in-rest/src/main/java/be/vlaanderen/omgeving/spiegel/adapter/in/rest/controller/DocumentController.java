package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Document;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdWriter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.ResourceMapper;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.application.port.in.DescribedResource;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.KnownDescription;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.shared.JenaException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.ETag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Answers the requests for one route of a document endpoint with the description of a resource.
 * {@link EndpointRegistrar} creates and registers it.
 *
 * <p>It writes the description itself, before there is a response. A message converter would be
 * called after the format is chosen, and not every format can express every description (ADR 0030).
 */
final class DocumentController implements EndpointController {

  private static final String CONTEXT_RELATION = "http://www.w3.org/ns/json-ld#context";

  private final EndpointRoute route;
  private final Document endpoint;
  private final GetResourceUseCase getResource;
  private final LargeResponses largeResponses;
  private final JsonLdWriter jsonLd;
  private final List<RdfFormat> formats;
  private final FormatNegotiation negotiation;

  DocumentController(
      EndpointRoute route,
      Document endpoint,
      GetResourceUseCase getResource,
      LargeResponses largeResponses,
      JsonLdWriter jsonLd) {
    this.route = route;
    this.endpoint = endpoint;
    this.getResource = getResource;
    this.largeResponses = largeResponses;
    this.jsonLd = jsonLd;
    formats = RdfFormat.of(route.tenant());
    negotiation = new FormatNegotiation(formats);
  }

  @Override
  public EndpointRoute route() {
    return route;
  }

  @Override
  public RateLimitPort.Kind kind() {
    return RateLimitPort.Kind.DOCUMENT;
  }

  public ResponseEntity<byte[]> describe(ServletWebRequest request)
      throws HttpRequestMethodNotSupportedException {
    EndpointRoute.checkMethod(request.getRequest());
    EndpointRoute.Requested requested = route.read(request.getRequest());
    String parameter = FormatNegotiation.parameter(request);
    RdfFormat suffix = requested.format();
    if (suffix != null && parameter != null && !suffix.extension().equals(parameter)) {
      throw new ProblemException(
          ProblemType.INVALID_REQUEST, "The format suffix and _format disagree.");
    }
    if (suffix != null && !formats.contains(suffix)) {
      throw new ProblemException(
          ProblemType.NOT_ACCEPTABLE,
          "The descriptions of this domain are not available in " + suffix.label() + ".");
    }
    // Before the data source is asked, because without an acceptable format there is no answer
    List<MediaType> acceptable =
        suffix != null ? List.of(suffix.mediaType()) : negotiation.resolveMediaTypes(request);
    boolean negotiated = suffix == null && parameter == null;

    URI base = route.tenant().base();
    SpResource resource =
        ResourceMapper.toResource(
            endpoint.resource().expand(base, requested.variables()),
            base + requested.path(),
            requested.variables(),
            endpoint.key());
    Profile profile = new Profile(endpoint.defaultProfile());
    IfNoneMatch known = IfNoneMatch.of(request);
    ResponseEntity<byte[]> notModified =
        notModified(
            request, known, resource, profile, RdfFormat.of(acceptable.getFirst()), negotiated);
    if (notModified != null) {
      return notModified;
    }
    DescribedResource described =
        getResource.getResourceDescription(UserContext.ANONYMOUS, resource, profile);

    Description description = described.description();
    RequestFilter.logCache(request.getRequest(), described.fromCache());
    logIncomplete(request, description);

    for (MediaType mediaType : acceptable) {
      RdfFormat format = RdfFormat.of(mediaType);
      Graph graph = description.graph();
      byte[] body =
          largeResponses.write(format, graph.size(), () -> write(graph, resource, format));
      if (body != null) {
        ETag tag = EntityTag.of(described.version(), resource, profile, format);
        // Spring compares the tag with those of the client, but does not know "*".
        HttpStatus status = known.isAny() ? HttpStatus.NOT_MODIFIED : HttpStatus.OK;
        ResponseEntity.BodyBuilder response = response(status, resource, format, tag, negotiated);
        addLinks(response, resource, description, format);
        if (known.isAny()) {
          return response.build();
        }
        largeResponses.hold(request.getRequest(), body);
        return response.body(body);
      }
    }
    ProblemException problem =
        new ProblemException(
            ProblemType.NOT_ACCEPTABLE,
            acceptable.stream()
                .map(mediaType -> RdfFormat.of(mediaType).label())
                .collect(
                    Collectors.joining(" or ", "The description cannot be expressed in ", ".")));
    throw negotiated ? problem.varyingOnAccept() : problem;
  }

  /**
   * Answers {@code 304} without asking the data source, if the client has the current version in
   * the format that it likes best. It can only have a tag for a format that SPieGeL has written, so
   * this also holds for the formats that cannot express every description.
   *
   * @return the response, or {@code null} if the description is needed first
   */
  private ResponseEntity<byte[]> notModified(
      ServletWebRequest request,
      IfNoneMatch known,
      SpResource resource,
      Profile profile,
      RdfFormat format,
      boolean negotiated) {
    if (known.isEmpty()) {
      return null;
    }
    KnownDescription current =
        getResource.findKnownDescription(UserContext.ANONYMOUS, resource, profile).orElse(null);
    if (current == null) {
      return null;
    }
    ETag tag = EntityTag.of(current.version(), resource, profile, format);
    if (!known.contains(tag)) {
      return null;
    }
    current
        .stored()
        .ifPresent(
            description -> {
              RequestFilter.logCache(request.getRequest(), true);
              logIncomplete(request, description);
            });
    ResponseEntity.BodyBuilder response =
        response(HttpStatus.NOT_MODIFIED, resource, format, tag, negotiated);
    // Without the description it is not known whether it is complete. A cache replaces the headers
    // of its copy by those of a 304, so all links are left out then, and it keeps the ones it has.
    current.stored().ifPresent(description -> addLinks(response, resource, description, format));
    return response.build();
  }

  private void logIncomplete(ServletWebRequest request, Description description) {
    if (!description.complete()) {
      RequestFilter.addToLog(request.getRequest(), "spiegel.endpoint", endpoint.key());
      RequestFilter.addToLog(request.getRequest(), "spiegel.ceiling_reached", true);
    }
  }

  /** The description in a format, or {@code null} if that format cannot express it. */
  private byte[] write(Graph description, SpResource resource, RdfFormat format) {
    try {
      int maxRepeated = route.tenant().maxTriples();
      if (format == RdfFormat.JSON_LD) {
        return jsonLd.write(description, resource.uri(), maxRepeated);
      }
      if (format == RdfFormat.JSON) {
        return jsonLd.writeJson(description, resource.uri(), maxRepeated);
      }
      ByteArrayOutputStream body = new ByteArrayOutputStream();
      RDFWriter.source(description).format(format.writer()).output(body);
      return body.toByteArray();
    } catch (JenaException e) {
      return switch (format) {
        case RDF_XML, JSON_LD, JSON -> null;
        case TURTLE, N_TRIPLES, RDF_JSON -> throw e;
      };
    }
  }

  private ResponseEntity.BodyBuilder response(
      HttpStatus status, SpResource resource, RdfFormat format, ETag tag, boolean negotiated) {
    String documentUri = resource.documentUri();
    String fileName = documentUri.substring(documentUri.lastIndexOf('/') + 1) + format.suffix();
    ResponseEntity.BodyBuilder response =
        ResponseEntity.status(status)
            .contentType(format.mediaType())
            .eTag(tag.formattedTag())
            .cacheControl(
                CacheControl.maxAge(route.tenant().maxAge()).cachePublic().mustRevalidate())
            // Without it, Spring adds one with the name f.txt to a URL that ends in .nt or .5
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(fileName).build().toString());
    if (negotiated) {
      response
          .varyBy(HttpHeaders.ACCEPT)
          .header(HttpHeaders.CONTENT_LOCATION, documentUri + format.suffix());
    }
    return response;
  }

  private void addLinks(
      ResponseEntity.BodyBuilder response,
      SpResource resource,
      Description description,
      RdfFormat format) {
    for (RdfFormat alternate : formats) {
      response.header(
          HttpHeaders.LINK,
          "<%s%s>; rel=\"alternate\"; type=\"%s\""
              .formatted(resource.documentUri(), alternate.suffix(), alternate.mediaType()));
    }
    if (format == RdfFormat.JSON) {
      response.header(
          HttpHeaders.LINK,
          "<%s>; rel=\"%s\"; type=\"%s\""
              .formatted(jsonLd.contextUrl(), CONTEXT_RELATION, RdfFormat.JSON_LD.mediaType()));
    }
    if (!description.complete()) {
      response.header(HttpHeaders.LINK, "<%s>; rel=\"type\"".formatted(Description.INCOMPLETE));
    }
  }
}
