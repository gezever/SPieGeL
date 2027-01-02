package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Caller;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Document;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Links;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Pages;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.RenderedPage;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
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
 * with a page of one of its lists. If the configuration says that another application has the page
 * of a resource, it sends people there (feature 009). {@link EndpointRegistrar} creates and
 * registers it.
 *
 * <p>It writes the description itself, before there is a response. A message converter would be
 * called after the format is chosen, and not every format can express every description (ADR 0030).
 */
final class DocumentController implements EndpointController {

  private final EndpointRoute route;
  private final Document endpoint;
  private final GetResourceUseCase getResource;
  private final Pages pages;
  private final LargeResponses largeResponses;
  private final GraphWriter graphs;
  private final List<Format> formats;
  private final FormatNegotiation<Format> negotiation;

  DocumentController(
      EndpointRoute route,
      Document endpoint,
      GetResourceUseCase getResource,
      Pages pages,
      LargeResponses largeResponses,
      GraphWriter graphs) {
    this.route = route;
    this.endpoint = endpoint;
    this.getResource = getResource;
    this.pages = pages;
    this.largeResponses = largeResponses;
    this.graphs = graphs;
    formats = Format.of(route.tenant());
    // Many programs accept everything, and another application may have no data for them
    negotiation =
        new FormatNegotiation<>(formats, endpoint.html() == null ? Set.of() : Set.of(Format.HTML));
  }

  @Override
  public EndpointRoute route() {
    return route;
  }

  @Override
  public String key() {
    return endpoint.key();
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
    Format suffix = requested.format();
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

    Caller caller = Caller.of(request.getRequest());
    URI base = route.tenant().base();
    String documentUri = base + requested.path();
    SpResource resource =
        ResourceMapper.toResource(
            endpoint.resource().expand(base, requested.variables()),
            documentUri,
            // Only the terms of a vocabulary are found by the URI of their document
            endpoint.fragments() ? route.tenant().pages().links().inData(documentUri) : documentUri,
            requested.variables(),
            endpoint.key(),
            endpoint.largeProperties());
    Profile profile = new Profile(endpoint.defaultProfile());
    ListPage page = ListParameters.read(request, resource, endpoint.largeProperties());
    // Another application does not know the pages of lists, nor the URLs with a format
    boolean htmlIsElsewhere = endpoint.html() != null && negotiated && page == null;
    if (htmlIsElsewhere && Format.of(acceptable.getFirst()) == Format.HTML) {
      return redirect(requested, resource, caller);
    }
    Answer answer = new Answer(request, caller, resource, profile, page, suffix, parameter);
    IfNoneMatch known = IfNoneMatch.of(request);
    ResponseEntity<byte[]> notModified =
        notModified(answer, known, Format.of(acceptable.getFirst()));
    if (notModified != null) {
      return notModified;
    }
    DescribedResource described =
        page == null
            ? getResource.getResourceDescription(caller.user(), resource, profile)
            : getResource.getPage(caller.user(), resource, page);

    Description description = described.description();
    RequestFilter.logCache(request.getRequest(), described.fromCache());
    logIncomplete(request, description);

    for (MediaType mediaType : acceptable) {
      Format format = Format.of(mediaType);
      if (htmlIsElsewhere && format == Format.HTML) {
        return redirect(requested, resource, caller);
      }
      RenderedPage html = format == Format.HTML ? writePage(description, answer) : null;
      byte[] body = html != null ? html.body() : write(description, answer, format);
      if (body != null) {
        // Without a tag, no client keeps a page that lacks names which the next one can have
        boolean lasting = html == null || html.complete();
        if (!lasting) {
          RequestFilter.addToLog(request.getRequest(), "spiegel.labels_missing", true);
        }
        ETag tag = lasting ? tag(answer, described.version(), format) : null;
        // Spring compares the tag with those of the client, but does not know "*".
        boolean isKnown = known.isAny() && lasting;
        HttpStatus status = isKnown ? HttpStatus.NOT_MODIFIED : HttpStatus.OK;
        ResponseEntity.BodyBuilder response = response(status, answer, format, tag);
        addLinks(response, answer, description, format);
        if (isKnown) {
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
                .map(mediaType -> Format.of(mediaType).label())
                .collect(
                    Collectors.joining(" or ", "The description cannot be expressed in ", ".")));
    throw negotiated ? problem.varyingOnAccept() : problem;
  }

  /** Sends a client on to the page in another application, without looking whether it exists. */
  private ResponseEntity<byte[]> redirect(
      EndpointRoute.Requested requested, SpResource resource, Caller caller) {
    try {
      String location =
          endpoint
              .html()
              .expand(route.tenant().base(), requested.variables(), resource.uri())
              .orElseThrow(() -> new ProblemException(ProblemType.NOT_FOUND));
      return Redirects.to(location, route.tenant(), caller).varyBy(HttpHeaders.ACCEPT).build();
    } catch (ProblemException problem) {
      throw problem.varyingOnAccept();
    }
  }

  /**
   * Answers {@code 304} without asking the data source, if the client has the current version in
   * the format that it likes best. It can only have a tag for a format that SPieGeL has written, so
   * this also holds for the formats that cannot express every description.
   *
   * @return the response, or {@code null} if the description is needed first
   */
  private ResponseEntity<byte[]> notModified(Answer answer, IfNoneMatch known, Format format) {
    if (known.isEmpty()) {
      return null;
    }
    KnownDescription current =
        (answer.page() == null
                ? getResource.findKnownDescription(
                    answer.caller().user(), answer.resource(), answer.profile())
                : getResource.findKnownPage(
                    answer.caller().user(), answer.resource(), answer.page()))
            .orElse(null);
    if (current == null) {
      return null;
    }
    ETag tag = tag(answer, current.version(), format);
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

  private ETag tag(Answer answer, String version, Format format) {
    String part = answer.page() == null ? answer.profile().name() : answer.page().uri();
    // The page of a list has a link that depends on where the page of the resource is
    boolean linksToOwnPage = answer.page() != null && endpoint.html() != null;
    String pageVersion = route.tenant().pages().version() + (linksToOwnPage ? " own" : "");
    return EntityTag.of(
        version, answer.caller().level(), answer.resource(), part, format, pageVersion);
  }

  private void logIncomplete(ServletWebRequest request, Description description) {
    if (!description.complete()) {
      RequestFilter.addToLog(request.getRequest(), "spiegel.endpoint", endpoint.key());
      RequestFilter.addToLog(request.getRequest(), "spiegel.ceiling_reached", true);
    }
  }

  private byte[] write(Description description, Answer answer, Format format) {
    // Whoever looks for a term does so by its URI, and not inside another that refers to it
    return graphs.write(description.graph(), answer.subjects(), terms(answer), format);
  }

  /** How the URIs of the terms of a vocabulary begin, or {@code null} for another endpoint. */
  private String terms(Answer answer) {
    return endpoint.fragments() ? answer.resource().documentInData() + "#" : null;
  }

  private RenderedPage writePage(Description description, Answer answer) {
    byte[] jsonLd = write(description, answer, Format.JSON_LD);
    List<Links.Format> others =
        formats.stream()
            .filter(format -> format != Format.HTML && (jsonLd != null || !format.isJsonLd()))
            .map(
                format ->
                    new Links.Format(
                        format.label(), answer.url(format), format.mediaType().toString()))
            .toList();
    Links links =
        Links.of(
            answer.canonicalUrl(),
            others,
            jsonLd == null ? null : new String(jsonLd, StandardCharsets.UTF_8));
    return answer.page() == null
        ? pages.describe(
            answer.caller().user(),
            route.tenant(),
            answer.resource(),
            terms(answer),
            description,
            links)
        : pages.list(
            answer.caller().user(),
            route.tenant(),
            answer.resource(),
            answer.page(),
            description,
            // Without a format, a visitor would leave for the other application
            endpoint.html() == null
                ? answer.resource().documentUri()
                : answer.resource().documentUri() + Format.HTML.suffix(),
            links);
  }

  /**
   * @param tag the entity tag, or {@code null} if clients may not keep the response
   */
  private ResponseEntity.BodyBuilder response(
      HttpStatus status, Answer answer, Format format, ETag tag) {
    String documentUri = answer.resource().documentUri();
    String fileName = documentUri.substring(documentUri.lastIndexOf('/') + 1) + format.suffix();
    Duration maxAge =
        format == Format.HTML ? route.tenant().maxAgeOfPages() : route.tenant().maxAge();
    ResponseEntity.BodyBuilder response =
        ResponseEntity.status(status)
            .contentType(format.contentType())
            .cacheControl(
                tag == null
                    ? answer.caller().own(CacheControl.noCache())
                    : answer.caller().shared(CacheControl.maxAge(maxAge)).mustRevalidate())
            // Without it, Spring adds one with the name f.txt to a URL that ends in .nt or .5
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.inline().filename(fileName).build().toString());
    if (tag != null) {
      response.eTag(tag.formattedTag());
    }
    if (format == Format.HTML) {
      response.headers(Pages.headers(route.tenant()));
    }
    if (answer.isNegotiated()) {
      response.varyBy(HttpHeaders.ACCEPT).header(HttpHeaders.CONTENT_LOCATION, answer.url(format));
    }
    return response;
  }

  private void addLinks(
      ResponseEntity.BodyBuilder response, Answer answer, Description description, Format format) {
    for (Format alternate : formats) {
      response.header(
          HttpHeaders.LINK,
          "<%s>; rel=\"alternate\"; type=\"%s\""
              .formatted(answer.url(alternate), alternate.mediaType()));
    }
    if (answer.page() != null) {
      addPageLinks(response, answer, description);
    }
    graphs.addContextLink(response, format);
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
      Caller caller,
      SpResource resource,
      Profile profile,
      ListPage page,
      Format suffix,
      String parameter) {

    /** Whether {@code Accept} decides on the format. */
    boolean isNegotiated() {
      return suffix == null && parameter == null;
    }

    /** The URL of this description or page without a format. */
    String canonicalUrl() {
      return page == null ? resource.documentUri() : page.uri();
    }

    /** The URIs of what comes first in JSON-LD. */
    List<String> subjects() {
      return page == null ? List.of(resource.uri()) : List.of(page.list().uri(), resource.uri());
    }

    /** The URL of this description or page in one format. */
    String url(Format format) {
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
