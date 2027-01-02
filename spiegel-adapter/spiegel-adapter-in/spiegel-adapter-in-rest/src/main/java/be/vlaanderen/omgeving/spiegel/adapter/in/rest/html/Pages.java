package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.in.FoundLabels;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.nio.charset.StandardCharsets;
import java.util.SequencedSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Makes the pages for people out of descriptions (ADR 0027). */
@Component
public class Pages {

  /**
   * Only the files of SPieGeL itself, and no scripts (FR-5 of feature 005). The JSON-LD in a page
   * is no script but data, which browsers do not run.
   */
  private static final String SECURITY_POLICY =
      "default-src 'none'; style-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none';"
          + " frame-ancestors 'none'";

  public static final MediaType CONTENT_TYPE =
      new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

  private final GetLabelsUseCase getLabels;
  private final PageRenderer renderer;

  Pages(GetLabelsUseCase getLabels, PageRenderer renderer) {
    this.getLabels = getLabels;
    this.renderer = renderer;
  }

  /**
   * The headers that only pages have.
   *
   * @param tenant the tenant of the page, or {@code null} if there is none
   */
  public static HttpHeaders headers(TenantConfiguration tenant) {
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.CONTENT_LANGUAGE, Frame.of(tenant).language());
    headers.set("Content-Security-Policy", SECURITY_POLICY);
    return headers;
  }

  /**
   * Makes the page of a description.
   *
   * @param user the caller, who only gets the labels that they may see
   */
  public RenderedPage describe(
      UserContext user,
      TenantConfiguration tenant,
      SpResource resource,
      Description description,
      Links links) {
    Graph graph = description.graph();
    OwnStatements own = new OwnStatements(graph, resource);
    Node thing = NodeFactory.createURI(resource.uri());
    SequencedSet<String> terms = DescriptionLayout.unnamedTerms(graph, own);
    if (!description.complete() && Labels.isMissing(graph, thing)) {
      // Its name can be among what was left out
      terms.addFirst(resource.uri());
    }
    FoundLabels labels = find(user, resource, terms);
    Names names = new Names(graph, labels.labels(), tenant.pages());
    DescriptionLayout layout =
        new DescriptionLayout(
            graph, resource, own, description.continued(), names, tenant.pages().languages());
    DescriptionPage page =
        new DescriptionPage(
            names.ofTerm(thing),
            !description.complete(),
            layout.properties(),
            layout.sections(),
            links);
    return render("description", tenant, page, labels);
  }

  /**
   * Makes a page of a list.
   *
   * @param user the caller, who only gets the labels that they may see
   * @param description the description of that page
   * @param resourceUrl the URL of SPieGeL's page of the resource
   */
  public RenderedPage list(
      UserContext user,
      TenantConfiguration tenant,
      SpResource resource,
      ListPage page,
      Description description,
      String resourceUrl,
      Links links) {
    ListLayout layout = new ListLayout(description.graph(), resource, page);
    FoundLabels labels = find(user, resource, layout.unnamedTerms());
    Names names = new Names(description.graph(), labels.labels(), tenant.pages());
    ValueOrder order = new ValueOrder(tenant.pages().languages());
    return render(
        "list",
        tenant,
        layout.content(names, order, resourceUrl, links, !description.complete()),
        labels);
  }

  /**
   * Makes the page of an error.
   *
   * @param tenant the tenant of the request, or {@code null} if there is none
   */
  public byte[] error(TenantConfiguration tenant, ErrorPage page) {
    return renderer.render("error", Frame.of(tenant), page);
  }

  private FoundLabels find(UserContext user, SpResource resource, SequencedSet<String> terms) {
    return getLabels.getLabels(user, resource.endpoint(), terms);
  }

  private RenderedPage render(
      String template, TenantConfiguration tenant, Record page, FoundLabels labels) {
    return new RenderedPage(renderer.render(template, Frame.of(tenant), page), labels.complete());
  }
}
