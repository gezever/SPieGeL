package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The members that belong on a page, out of an answer that has one more if there is a next page.
 *
 * <p>That one is the last in the order of the data source. Some order by code point, and others,
 * such as Jena, by the halves of UTF-16. These differ only for characters outside the basic plane.
 *
 * @param links the triples from the resource to the members, by code point
 * @param hasMore whether there is a member after them
 */
record MemberSelection(List<Triple> links, boolean hasMore) {

  /** In UTF-8, the order of the bytes is that of the code points. */
  private static final Comparator<Triple> BY_CODE_POINT =
      Comparator.comparing(
          triple -> triple.getObject().getURI().getBytes(StandardCharsets.UTF_8),
          Arrays::compareUnsigned);

  private static final Comparator<Triple> BY_UTF_16 =
      Comparator.comparing(triple -> triple.getObject().getURI());

  /**
   * Selects the members in an answer.
   *
   * @param exactAnswer asks for the members of the page without the one too many. It is only used
   *     when it is not certain which one that is
   */
  static MemberSelection of(
      Graph answer, String resource, LargeProperty property, Supplier<Graph> exactAnswer) {
    List<Triple> links = links(answer, resource, property);
    if (links.size() <= property.pageSize()) {
      return new MemberSelection(links, false);
    }
    if (!links.getLast().equals(Collections.max(links, BY_UTF_16))) {
      return new MemberSelection(links(exactAnswer.get(), resource, property), true);
    }
    return new MemberSelection(links.subList(0, property.pageSize()), true);
  }

  private static List<Triple> links(Graph answer, String resource, LargeProperty property) {
    return answer
        .find(NodeFactory.createURI(resource), NodeFactory.createURI(property.iri()), Node.ANY)
        .filterKeep(triple -> triple.getObject().isURI())
        .toList()
        .stream()
        .sorted(BY_CODE_POINT)
        .toList();
  }

  /**
   * The labels and types of the selected members.
   *
   * @param properties the large properties for which the answer holds members
   */
  static List<Triple> labels(
      Graph answer,
      String resource,
      List<LargeProperty> properties,
      List<MemberSelection> selections) {
    Set<Node> members =
        selections.stream()
            .flatMap(selection -> selection.links().stream())
            .map(Triple::getObject)
            .collect(Collectors.toSet());
    Node subject = NodeFactory.createURI(resource);
    Set<Node> links =
        properties.stream()
            .map(property -> NodeFactory.createURI(property.iri()))
            .collect(Collectors.toSet());
    return answer
        .find()
        .filterKeep(triple -> members.contains(triple.getSubject()))
        // A resource can be a member of its own list. Its links to members are not labels
        .filterDrop(
            triple -> triple.getSubject().equals(subject) && links.contains(triple.getPredicate()))
        .toList();
  }
}
