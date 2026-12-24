package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import java.util.Objects;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.GraphUtil;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * Describes a resource with what the data source returns (ADR 0032).
 *
 * <p>The service leaves nothing out of that description. It only adds the links between the
 * resource and the document that describes it (FR-URI-07).
 */
public class GetResourceService implements GetResourceUseCase {

  private static final String FOAF = "http://xmlns.com/foaf/0.1/";
  private static final Node PRIMARY_TOPIC = NodeFactory.createURI(FOAF + "primaryTopic");
  private static final Node PAGE = NodeFactory.createURI(FOAF + "page");

  private final ResourceRepository resourceRepository;

  public GetResourceService(ResourceRepository resourceRepository) {
    this.resourceRepository = Objects.requireNonNull(resourceRepository, "resourceRepository");
  }

  @Override
  public Graph getResourceDescription(
      UserContext userContext, SpResource resource, Profile profile) {
    Graph found =
        resourceRepository
            .findByResource(userContext, resource, profile)
            .filter(graph -> !graph.isEmpty())
            .orElseThrow(() -> new ResourceNotFoundException(resource));

    Graph description = GraphMemFactory.createDefaultGraph();
    GraphUtil.addInto(description, found);
    addDocumentLinks(description, resource);
    return description;
  }

  private static void addDocumentLinks(Graph description, SpResource resource) {
    if (resource.uri().equals(resource.document())) {
      return;
    }
    Node thing = NodeFactory.createURI(resource.uri());
    Node document = NodeFactory.createURI(resource.document());
    description.add(document, PRIMARY_TOPIC, thing);
    description.add(thing, PAGE, document);
  }
}
