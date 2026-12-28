package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/**
 * The lists in a graph that can be written as a list, such as {@code @list} in JSON-LD, which has
 * no place for the identity of the list. A list therefore has exactly one node that refers to it,
 * by a property that is not itself part of a list. Without that last rule, a list could contain
 * itself. That property is not {@code rdf:type} either, because {@code @type} only holds names.
 */
public final class RdfLists {

  private static final Node FIRST = RDF.first.asNode();
  private static final Node REST = RDF.rest.asNode();
  private static final Node TYPE = RDF.type.asNode();
  private static final Node NIL = RDF.nil.asNode();

  private final Graph graph;
  private final Map<Node, List<Node>> members = new HashMap<>();
  private final Set<Node> cells = new HashSet<>();
  private final Set<Node> holders = new HashSet<>();

  public RdfLists(Graph graph) {
    this.graph = graph;
    if (graph.contains(Node.ANY, FIRST, Node.ANY)) {
      graph.find().forEachRemaining(this::readList);
      findHolders();
    }
  }

  /** The members of the list that starts with a node, or {@code null} if it is not a list. */
  public List<Node> members(Node node) {
    return node.equals(NIL) ? List.of() : members.get(node);
  }

  /** Whether a node is one of those that make up a list. It is not written by itself. */
  public boolean isCell(Node node) {
    return cells.contains(node);
  }

  /** Whether a list is among the values of a node, or of the blank nodes within it. */
  boolean isIn(Node node) {
    return holders.contains(node);
  }

  private void readList(Triple triple) {
    Node start = triple.getObject();
    Node predicate = triple.getPredicate();
    if (!start.isBlank()
        || predicate.equals(FIRST)
        || predicate.equals(REST)
        || predicate.equals(TYPE)) {
      return;
    }
    List<Node> found = new ArrayList<>();
    Set<Node> visited = new HashSet<>();
    Node cell = start;
    while (!cell.equals(NIL)) {
      Node first = null;
      Node rest = null;
      int statements = 0;
      Iterator<Triple> properties = graph.find(cell, Node.ANY, Node.ANY);
      while (properties.hasNext()) {
        Triple property = properties.next();
        statements++;
        if (property.getPredicate().equals(FIRST)) {
          first = property.getObject();
        } else if (property.getPredicate().equals(REST)) {
          rest = property.getObject();
        }
      }
      if (!cell.isBlank()
          || statements != 2
          || first == null
          || rest == null
          || !hasOneReference(cell)
          || !visited.add(cell)) {
        return;
      }
      found.add(first);
      cell = rest;
    }
    members.put(start, List.copyOf(found));
    cells.addAll(visited);
    holders.add(triple.getSubject());
  }

  private boolean hasOneReference(Node node) {
    Iterator<Triple> references = graph.find(Node.ANY, Node.ANY, node);
    if (!references.hasNext()) {
      return false;
    }
    references.next();
    return !references.hasNext();
  }

  private void findHolders() {
    Deque<Node> open = new ArrayDeque<>(holders);
    while (!open.isEmpty()) {
      Node node = open.pop();
      if (node.isBlank()) {
        graph
            .find(Node.ANY, Node.ANY, node)
            .forEachRemaining(
                reference -> {
                  if (holders.add(reference.getSubject())) {
                    open.push(reference.getSubject());
                  }
                });
      }
    }
  }
}
