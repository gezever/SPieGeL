package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Orders the blank nodes of a graph by what the graph says about them, because their labels differ
 * from fetch to fetch (AC-1.7 of feature 005).
 *
 * <p>Each node starts with the same number. In every round it gets a new one, made from the numbers
 * and terms around it, until that tells no more nodes apart. Nodes that still have the same number
 * look the same on a page.
 */
final class BlankNodes {

  /** Enough for what people can follow. It bounds the time for a long chain of blank nodes. */
  private static final int MAX_ROUNDS = 50;

  private final Map<Node, Long> numbers = new HashMap<>();
  private final Map<Node, String> statements = new HashMap<>();

  private record Edge(Node node, long label, Node neighbour) {}

  BlankNodes(Graph graph) {
    List<Edge> edges = new ArrayList<>();
    Map<Node, List<String>> ownStatements = new HashMap<>();
    for (Triple triple : graph.find().toList()) {
      Node subject = triple.getSubject();
      Node object = triple.getObject();
      String predicate = key(triple.getPredicate());
      if (object.isBlank()) {
        numbers.put(object, 0L);
        edges.add(new Edge(object, hash("<" + predicate), subject));
      }
      if (subject.isBlank()) {
        numbers.put(subject, 0L);
        edges.add(new Edge(subject, hash(">" + predicate), object));
        if (!object.isBlank()) {
          ownStatements
              .computeIfAbsent(subject, any -> new ArrayList<>())
              .add(predicate + " " + key(object));
        }
      }
    }
    ownStatements.forEach(
        (node, texts) -> {
          Collections.sort(texts);
          statements.put(node, String.join("\n", texts));
        });
    Map<Node, Long> terms = new HashMap<>();
    int distinct = numbers.isEmpty() ? 0 : 1;
    for (int round = 0; round < MAX_ROUNDS && distinct < numbers.size(); round++) {
      Map<Node, Long> next = new HashMap<>();
      for (Edge edge : edges) {
        Long neighbour = numbers.get(edge.neighbour());
        if (neighbour == null) {
          neighbour = terms.computeIfAbsent(edge.neighbour(), term -> hash(key(term)));
        }
        // A sum, because the order in which the graph gives its triples does not count
        next.merge(edge.node(), mix(edge.label() * 31 + neighbour), Long::sum);
      }
      next.replaceAll((node, sum) -> mix(sum));
      int found = new HashSet<>(next.values()).size();
      numbers.putAll(next);
      if (found == distinct) {
        break;
      }
      distinct = found;
    }
  }

  /** By what each says itself, and then by what is around it. */
  int compare(Node left, Node right) {
    int order = statements.getOrDefault(left, "").compareTo(statements.getOrDefault(right, ""));
    return order != 0 ? order : Long.compare(numbers.get(left), numbers.get(right));
  }

  /** A text for a term, the same on every node. A blank node is the same as any other. */
  static String key(Node term) {
    if (term.isURI()) {
      return "<" + term.getURI() + ">";
    }
    if (term.isLiteral()) {
      return "\"%s\"@%s--%s^^%s"
          .formatted(
              term.getLiteralLexicalForm(),
              term.getLiteralLanguage(),
              term.getLiteralBaseDirection(),
              term.getLiteralDatatypeURI());
    }
    if (term.isTripleTerm()) {
      Triple triple = term.getTriple();
      return "<<( %s %s %s )>>"
          .formatted(key(triple.getSubject()), key(triple.getPredicate()), key(triple.getObject()));
    }
    return "[]";
  }

  private static long hash(String text) {
    long hash = 0xcbf29ce484222325L;
    for (int i = 0; i < text.length(); i++) {
      hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
    }
    return mix(hash);
  }

  private static long mix(long value) {
    long mixed = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
    mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
    return mixed ^ (mixed >>> 31);
  }
}
