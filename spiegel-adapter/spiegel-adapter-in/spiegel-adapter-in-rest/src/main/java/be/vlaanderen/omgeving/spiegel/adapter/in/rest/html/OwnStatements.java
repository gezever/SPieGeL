package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Hydra;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.HashSet;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.vocabulary.FOAF;
import org.apache.jena.vocabulary.RDF;

/**
 * Knows what SPieGeL itself has added to a description. A page does not show these statements: it
 * has links and notices instead (FR-2 of feature 005).
 */
final class OwnStatements {

  private final Set<Triple> statements = new HashSet<>();
  private final Set<Node> subjects = new HashSet<>();

  /**
   * @param page the page of a list, or {@code null} for the description itself
   */
  OwnStatements(Graph graph, SpResource resource, ListPage page) {
    Node thing = NodeFactory.createURI(resource.uri());
    Node document = NodeFactory.createURI(resource.documentUri());
    statements.add(Triple.create(thing, FOAF.page.asNode(), document));
    statements.add(Triple.create(document, FOAF.primaryTopic.asNode(), thing));
    Node incomplete = NodeFactory.createURI(Description.INCOMPLETE);
    statements.add(Triple.create(document, RDF.type.asNode(), incomplete));
    for (ResourceList list : resource.lists()) {
      Node collection = NodeFactory.createURI(list.uri());
      Node hasCollection = NodeFactory.createURI(Hydra.COLLECTION);
      statements.add(Triple.create(thing, hasCollection, collection));
      subjects.add(collection);
      graph
          .find(collection, NodeFactory.createURI(Hydra.MEMBER_ASSERTION), Node.ANY)
          .forEachRemaining(triple -> subjects.add(triple.getObject()));
    }
    if (page != null) {
      subjects.add(NodeFactory.createURI(page.uri()));
    }
  }

  boolean contains(Triple triple) {
    return subjects.contains(triple.getSubject()) || statements.contains(triple);
  }
}
