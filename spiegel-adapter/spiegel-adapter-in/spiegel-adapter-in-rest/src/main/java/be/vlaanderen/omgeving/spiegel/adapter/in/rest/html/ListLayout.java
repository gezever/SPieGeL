package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.model.Hydra;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** Finds what the page of a list shows in its description (Story 4 of feature 005). */
final class ListLayout {

  private final Graph graph;
  private final SpResource resource;
  private final ListPage page;

  ListLayout(Graph graph, SpResource resource, ListPage page) {
    this.graph = graph;
    this.resource = resource;
    this.page = page;
  }

  /**
   * The terms that need a label. The description of a page is about its members, and has no label
   * of the resource.
   */
  SequencedSet<String> unnamedTerms() {
    SequencedSet<String> terms = new LinkedHashSet<>(List.of(resource.uri(), property()));
    members().stream()
        .flatMap(member -> types(member).stream())
        .map(Node::getURI)
        .forEach(terms::add);
    return terms;
  }

  /**
   * @param resourceUrl the URL of the page of the resource
   * @param incomplete whether the description leaves something out
   */
  ListPageContent content(
      Names names, ValueOrder order, String resourceUrl, Links links, boolean incomplete) {
    return new ListPageContent(
        names.ofTerm(NodeFactory.createURI(resource.uri())),
        resourceUrl,
        names.ofProperty(NodeFactory.createURI(property())),
        page.number(),
        incomplete,
        members().stream()
            .map(
                member ->
                    new Member(
                        names.ofResource(member),
                        types(member).stream()
                            .map(names::ofTerm)
                            .sorted(order.names())
                            .map(Name::text)
                            .toList()))
            .toList(),
        page.number() == 1 ? null : linked(Hydra.FIRST),
        linked(Hydra.PREVIOUS),
        linked(Hydra.NEXT),
        links);
  }

  private String property() {
    return page.list().property();
  }

  /** In the order of their IRIs, as in JSON-LD (AC-4.3 of feature 005). */
  private List<Node> members() {
    return objects(page.list().uri(), Hydra.MEMBER).stream()
        .sorted(Comparator.comparing(Node::getURI))
        .toList();
  }

  private List<Node> types(Node member) {
    return graph
        .find(member, RDF.type.asNode(), Node.ANY)
        .mapWith(Triple::getObject)
        .filterKeep(Node::isURI)
        .toList();
  }

  /** The page next to this one, or {@code null}. */
  private String linked(String property) {
    return objects(page.uri(), property).stream().map(Node::getURI).findFirst().orElse(null);
  }

  private List<Node> objects(String subject, String property) {
    return graph
        .find(NodeFactory.createURI(subject), NodeFactory.createURI(property), Node.ANY)
        .mapWith(Triple::getObject)
        .toList();
  }
}
