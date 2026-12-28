package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Document;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdWriter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.ListParameters;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.ResourceMapper;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.application.port.in.DescribedResource;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.KnownDescription;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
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
 * Answers the requests for one route of a document endpoint with the description of a resource, or
 * with a page of one of its lists. {@link EndpointRegistrar} creates and registers it.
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
            endpoint.key(),
            endpoint.largeProperties());
    Profile profile = new Profile(endpoint.defaultProfile());
    ListPage page = ListParameters.read(request, resource, endpoint.largeProperties());
    Answer answer = new Answer(request, resource, profile, page, suffix, parameter);
    IfNoneMatch known = IfNoneMatch.of(request);
    ResponseEntity<byte[]> notModified =
        notModified(answer, known, RdfFormat.of(acceptable.getFirst()));
    if (notModified != null) {
      return notModified;
    }
    DescribedResource described =
        page == null
            ? getResource.getResourceDescription(UserContext.ANONYMOUS, resource, profile)
            : getResource.getPage(UserContext.ANONYMOUS, resource, page);

    Description description = described.description();
    RequestFilter.logCache(request.getRequest(), described.fromCache());
    logIncomplete(request, description);

    for (MediaType mediaType : acceptable) {
      RdfFormat format = RdfFormat.of(mediaType);
      byte[] body = write(description.graph(), answer, format);
      if (body != null) {
        ETag tag = answer.tag(described.version(), format);
        // Spring compares the tag with those of the client, but does not know "*".
        HttpStatus status = known.isAny() ? HttpStatus.NOT_MODIFIED : HttpStatus.OK;
        ResponseEntity.BodyBuilder response = response(status, answer, format, tag);
        addLinks(response, answer, description, format);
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
  private ResponseEntity<byte[]> notModified(Answer answer, IfNoneMatch known, RdfFormat format) {
    if (known.isEmpty()) {
      return null;
    }
    KnownDescription current =
        (answer.page() == null
                ? getResource.findKnownDescription(
                    UserContext.ANONYMOUS, answer.resource(), answer.profile())
                : getResource.findKnownPage(
                    UserContext.ANONYMOUS, answer.resource(), answer.page()))
            .orElse(null);
    if (current == null) {
      return null;
    }
    ETag tag = answer.tag(current.version(), format);
    if (!known.contains(tag)) {
      return null;
    }
    current
        .stored()
        .ifPresent(
            description -> {
              RequestFilter.logCache(answer.request().getRequest(), true);
              logIncomplete(answer.request(), description);
            });
    ResponseEntity.BodyBuilder response = response(HttpStatus.NOT_MODIFIED, answer, format, tag);
    // Without the description it is not known whether it is complete. A cache replaces the headers
    // of its copy by those of a 304, so all links are left out then, and it keeps the ones it has.
    current.stored().ifPresent(description -> addLinks(response, answer, description, format));
    return response.build();
  }

  private void logIncomplete(ServletWebRequest request, Description description) {
    if (!description.complete()) {
      RequestFilter.addToLog(request.getRequest(), "spiegel.endpoint", endpoint.key());
      RequestFilter.addToLog(request.getRequest(), "spiegel.ceiling_reached", true);
    }
  }

  /** The description in a format, or {@code null} if that format cannot express it. */
  private byte[] write(Graph description, Answer answer, RdfFormat format) {
    try {
      int maxRepeated = route.tenant().maxTriples();
      if (format == RdfFormat.JSON_LD) {
        return jsonLd.write(description, answer.subjects(), maxRepeated);
      }
      if (format == RdfFormat.JSON) {
        return jsonLd.writeJson(description, answer.subjects(), maxRepeated);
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
      HttpStatus status, Answer answer, RdfFormat format, ETag tag) {
    String documentUri = answer.resource().documentUri();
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
    if (answer.isNegotiated()) {
      response.varyBy(HttpHeaders.ACCEPT).header(HttpHeaders.CONTENT_LOCATION, answer.url(format));
    }
    return response;
  }

  private void addLinks(
      ResponseEntity.BodyBuilder response,
      Answer answer,
      Description description,
      RdfFormat format) {
    for (RdfFormat alternate : formats) {
      response.header(
          HttpHeaders.LINK,
          "<%s>; rel=\"alternate\"; type=\"%s\""
              .formatted(answer.url(alternate), alternate.mediaType()));
    }
    if (answer.page() != null) {
      addPageLinks(response, answer, description);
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

  /** The same links as in the page itself, but in the format in which this one was asked for. */
  private static void addPageLinks(
      ResponseEntity.BodyBuilder response, Answer answer, Description description) {
    ListPage page = answer.page();
    addPageLink(response, answer, 1, "first");
    if (page.number() > 1) {
      addPageLink(response, answer, page.number() - 1, "prev");
    }
    if (description.continued().contains(page.list().property())) {
      addPageLink(response, answer, page.number() + 1, "next");
    }
  }

  private static void addPageLink(
      ResponseEntity.BodyBuilder response, Answer answer, int number, String relation) {
    response.header(
        HttpHeaders.LINK, "<%s>; rel=\"%s\"".formatted(answer.pageUrl(number), relation));
  }

  /**
   * What a request asks for.
   *
   * @param page the page of a list, or {@code null} for the description itself
   * @param suffix the format in the path, or {@code null}
   * @param parameter the value of {@code _format}, or {@code null}
   */
  private record Answer(
      ServletWebRequest request,
      SpResource resource,
      Profile profile,
      ListPage page,
      RdfFormat suffix,
      String parameter) {

    /** Whether {@code Accept} decides on the format. */
    boolean isNegotiated() {
      return suffix == null && parameter == null;
    }

    ETag tag(String version, RdfFormat format) {
      return EntityTag.of(version, resource, page == null ? profile.name() : page.uri(), format);
    }

    /** The URIs of what comes first in JSON-LD. */
    List<String> subjects() {
      return page == null ? List.of(resource.uri()) : List.of(page.list().uri(), resource.uri());
    }

    /** The URL of this description or page in one format. */
    String url(RdfFormat format) {
      return page == null
          ? resource.documentUri() + format.suffix()
          : ListParameters.withSuffix(resource, page, format.suffix());
    }

    /** The URL of another page of the same list, with the format as it is in this request. */
    String pageUrl(int number) {
      ListPage other = new ListPage(page.list(), number);
      if (suffix != null) {
        return ListParameters.withSuffix(resource, other, suffix.suffix());
      }
      return parameter == null
          ? other.uri()
          : other.uri() + "&" + FormatNegotiation.PARAMETER + "=" + parameter;
    }
  }
}
