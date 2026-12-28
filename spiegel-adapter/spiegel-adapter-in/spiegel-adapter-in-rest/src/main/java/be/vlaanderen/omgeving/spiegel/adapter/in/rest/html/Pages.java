package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.in.FoundLabels;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.SequencedSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.springframework.http.HttpHeaders;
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

  private final GetLabelsUseCase getLabels;
  private final PageRenderer renderer;

  Pages(GetLabelsUseCase getLabels, PageRenderer renderer) {
    this.getLabels = getLabels;
    this.renderer = renderer;
  }

  /** The headers that only pages have. */
  public static HttpHeaders headers(TenantConfiguration tenant) {
    return headers(Frame.of(tenant).language());
  }

  static HttpHeaders headers(String language) {
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.CONTENT_LANGUAGE, language);
    headers.set("Content-Security-Policy", SECURITY_POLICY);
    return headers;
  }

  /** Makes the page of a description. */
  public RenderedPage describe(
      TenantConfiguration tenant, SpResource resource, Description description, Links links) {
    Graph graph = description.graph();
    OwnStatements own = new OwnStatements(graph, resource);
    FoundLabels labels = find(resource, DescriptionLayout.unnamedTerms(graph, own));
    Names names = new Names(graph, labels.labels(), tenant.pages());
    DescriptionLayout layout =
        new DescriptionLayout(
            graph, resource, own, description.continued(), names, tenant.pages().languages());
    DescriptionPage page =
        new DescriptionPage(
            names.ofResource(NodeFactory.createURI(resource.uri())),
            !description.complete(),
            layout.properties(),
            layout.sections(),
            links);
    return render("description", tenant, page, labels);
  }

  /**
   * Makes a page of a list.
   *
   * @param description the description of that page
   */
  public RenderedPage list(
      TenantConfiguration tenant,
      SpResource resource,
      ListPage page,
      Description description,
      Links links) {
    ListLayout layout = new ListLayout(description.graph(), resource, page);
    FoundLabels labels = find(resource, layout.unnamedTerms());
    Names names = new Names(description.graph(), labels.labels(), tenant.pages());
    ValueOrder order = new ValueOrder(tenant.pages().languages());
    return render("list", tenant, layout.content(names, order, links), labels);
  }

  private FoundLabels find(SpResource resource, SequencedSet<String> terms) {
    return getLabels.getLabels(UserContext.ANONYMOUS, resource.endpoint(), terms);
  }

  private RenderedPage render(
      String template, TenantConfiguration tenant, Record page, FoundLabels labels) {
    return new RenderedPage(renderer.render(template, Frame.of(tenant), page), labels.complete());
  }
}
