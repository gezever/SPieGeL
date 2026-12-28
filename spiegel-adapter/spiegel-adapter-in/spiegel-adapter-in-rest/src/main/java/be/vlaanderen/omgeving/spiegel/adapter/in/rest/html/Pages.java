package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.in.FoundLabels;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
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

  /**
   * Makes the page of a description.
   *
   * @param page the page of a list, or {@code null} for the description itself
   */
  public RenderedPage describe(
      TenantConfiguration tenant,
      SpResource resource,
      ListPage page,
      Description description,
      Links links) {
    Graph graph = description.graph();
    OwnStatements own = new OwnStatements(graph, resource, page);
    FoundLabels labels =
        getLabels.getLabels(
            UserContext.ANONYMOUS, resource.endpoint(), DescriptionLayout.unnamedTerms(graph, own));
    Names names = new Names(graph, labels.labels(), tenant.pages());
    DescriptionLayout layout =
        new DescriptionLayout(
            graph, resource, own, description.continued(), names, tenant.pages().languages());
    Frame frame = Frame.of(tenant);
    DescriptionPage content =
        new DescriptionPage(
            names.ofResource(NodeFactory.createURI(resource.uri())),
            !description.complete(),
            layout.properties(),
            layout.sections(),
            links);
    return new RenderedPage(renderer.render("description", frame, content), labels.complete());
  }
}
