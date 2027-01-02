package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Lays out graphs that nobody would think of. A failure names its seed. */
class DescriptionLayoutRandomTest {

  static {
    JenaSystem.init();
  }

  private static final int GRAPHS = 4_000;
  private static final Node FIRST = RDF.first.asNode();
  private static final Node REST = RDF.rest.asNode();
  private static final Node NIL = RDF.nil.asNode();

  @Test
  @DisplayName("AC-1.2, AC-1.4 every triple of a random graph is on its page, once")
  void showsEveryTriple() {
    for (int seed = 0; seed < GRAPHS; seed++) {
      List<Triple> triples = random(new Random(seed));
      Graph graph = graph(triples);
      DescriptionLayout layout = DescriptionLayoutTest.layout(graph, Set.of());

      Shown shown = new Shown();
      shown.add(layout.properties());
      for (Section section : layout.sections()) {
        if (section.anchor() != null) {
          shown.anchors.add(section.anchor());
        }
        shown.add(section.properties());
      }
      List<String> expected = new ArrayList<>();
      for (Triple triple : graph.find().toList()) {
        Node subject = triple.getSubject();
        if (!isOnlyNamed(graph, subject)) {
          expected.add(statement(triple.getPredicate().getURI(), key(triple.getObject())));
        }
      }
      assertThat(shown.statements).as("seed " + seed).containsExactlyInAnyOrderElementsOf(expected);
      assertThat(shown.anchors).as("seed " + seed).doesNotHaveDuplicates();
      assertThat(shown.anchors).as("seed " + seed).containsAll(shown.references);
    }
  }

  @Test
  @DisplayName("014 AC-2.2, AC-3.2 every term has one anchor, and no two anchors are the same")
  void hasEveryTerm() {
    String terms = "https://example.org/ns/";
    for (int seed = 0; seed < GRAPHS; seed++) {
      Graph graph = graph(random(new Random(seed)));
      DescriptionLayout layout = DescriptionLayoutTest.layout(graph, Set.of(), terms);

      Shown shown = new Shown();
      shown.add(layout.properties());
      for (Section section : layout.sections()) {
        if (section.anchor() != null) {
          shown.anchors.add(section.anchor());
        }
        shown.add(section.properties());
      }
      Set<String> expected = new HashSet<>();
      for (Triple triple : graph.find().toList()) {
        Node subject = triple.getSubject();
        if (subject.isURI()
            && subject.getURI().startsWith(terms)
            && !subject.equals(DescriptionLayoutTest.uri("x"))) {
          expected.add(subject.getURI().substring(terms.length()));
        }
      }
      assertThat(shown.anchors).as("seed " + seed).doesNotHaveDuplicates().containsAll(expected);
    }
  }

  @Test
  @DisplayName("AC-1.7 the same graph from another node, in another order, gives the same page")
  void keepsOrder() {
    for (int seed = 0; seed < GRAPHS; seed++) {
      Random random = new Random(seed);
      List<Triple> triples = random(random);
      List<Triple> copy = new ArrayList<>();
      Map<Node, Node> renamed = new HashMap<>();
      for (Triple triple : triples) {
        copy.add(
            Triple.create(
                rename(triple.getSubject(), renamed),
                triple.getPredicate(),
                rename(triple.getObject(), renamed)));
      }
      Collections.shuffle(copy, random);

      DescriptionLayout original = DescriptionLayoutTest.layout(graph(triples), Set.of());
      DescriptionLayout other = DescriptionLayoutTest.layout(graph(copy), Set.of());

      assertThat(other.properties()).as("seed " + seed).isEqualTo(original.properties());
      assertThat(other.sections()).as("seed " + seed).isEqualTo(original.sections());
    }
  }

  private static Node rename(Node node, Map<Node, Node> renamed) {
    return node.isBlank()
        ? renamed.computeIfAbsent(node, any -> NodeFactory.createBlankNode())
        : node;
  }

  private static boolean isOnlyNamed(Graph graph, Node subject) {
    return subject.isURI()
        && !subject.equals(DescriptionLayoutTest.uri("x"))
        && (graph.contains(Node.ANY, Node.ANY, subject)
            || graph.contains(Node.ANY, subject, Node.ANY))
        && graph
            .find(subject, Node.ANY, Node.ANY)
            .filterDrop(
                triple ->
                    triple.getPredicate().equals(RDF.type.asNode())
                        ? triple.getObject().isURI()
                        : Labels.KINDS.contains(triple.getPredicate())
                            && triple.getObject().isLiteral())
            .toList()
            .isEmpty();
  }

  private static String statement(String predicate, String object) {
    return predicate + " " + object;
  }

  /** What a page can show of a term: not which blank node it is. */
  private static String key(Node node) {
    if (node.isBlank()) {
      return "[]";
    }
    return node.isURI()
        ? node.getURI()
        : key(node.getLiteralLexicalForm(), node.getLiteralLanguage());
  }

  private static String key(String text, String language) {
    return "'" + text + "'@" + (language == null ? "" : language);
  }

  /** Everything on a page, turned back into statements. */
  private static final class Shown {

    final List<String> statements = new ArrayList<>();
    final List<String> anchors = new ArrayList<>();
    final List<String> references = new ArrayList<>();

    void add(List<Property> properties) {
      for (Property property : properties) {
        for (Value value : property.values()) {
          statements.add(statement(property.name().iri(), show(value)));
        }
      }
    }

    private String show(Value value) {
      if (value.link() != null) {
        return value.link().iri();
      }
      if (value.literal() != null) {
        return key(value.literal().text().text(), value.literal().text().language());
      }
      if (value.items() != null) {
        for (int i = 0; i < value.items().size(); i++) {
          statements.add(statement(FIRST.getURI(), show(value.items().get(i))));
          boolean last = i == value.items().size() - 1;
          statements.add(statement(REST.getURI(), last ? NIL.getURI() : "[]"));
        }
        return value.items().isEmpty() ? NIL.getURI() : "[]";
      }
      if (value.reference() != null) {
        references.add(value.reference().anchor());
      } else {
        anchors.add(value.nested().anchor());
        add(value.nested().properties());
      }
      return "[]";
    }
  }

  private static Graph graph(List<Triple> triples) {
    Graph graph = GraphMemFactory.createDefaultGraphSameTerm();
    triples.forEach(graph::add);
    return graph;
  }

  /** A small graph with many circles, shared blank nodes, lists, faulty lists and labels. */
  private static List<Triple> random(Random random) {
    List<Triple> triples = new ArrayList<>();
    Node[] nodes = new Node[2 + random.nextInt(9)];
    nodes[0] = DescriptionLayoutTest.uri("x");
    for (int i = 1; i < nodes.length; i++) {
      nodes[i] =
          random.nextInt(3) == 0
              ? DescriptionLayoutTest.uri("n" + i)
              : NodeFactory.createBlankNode();
    }
    Node[] predicates = {
      DescriptionLayoutTest.uri("p"),
      DescriptionLayoutTest.uri("q"),
      Labels.KINDS.get(1),
      RDF.type.asNode()
    };
    for (int i = random.nextInt(24); i >= 0; i--) {
      Node subject =
          random.nextInt(10) == 0
              ? predicates[random.nextInt(2)]
              : nodes[random.nextInt(nodes.length)];
      Node predicate = predicates[random.nextInt(predicates.length)];
      triples.add(Triple.create(subject, predicate, object(random, nodes, triples)));
    }
    if (random.nextInt(4) == 0) {
      Node any = nodes[random.nextInt(nodes.length)];
      triples.add(Triple.create(any, REST, nodes[random.nextInt(nodes.length)]));
    }
    return triples.stream().distinct().toList();
  }

  private static Node object(Random random, Node[] nodes, List<Triple> triples) {
    return switch (random.nextInt(10)) {
      case 0 -> NodeFactory.createLiteralString("text " + random.nextInt(3));
      case 1 -> NodeFactory.createLiteralLang("text " + random.nextInt(3), "nl");
      case 2 -> NodeFactory.createLiteralDT("" + random.nextInt(20), XSDDatatype.XSDinteger);
      case 3 -> {
        Node list = NIL;
        for (int i = random.nextInt(4); i > 0; i--) {
          Node cell = NodeFactory.createBlankNode();
          triples.add(Triple.create(cell, FIRST, nodes[random.nextInt(nodes.length)]));
          triples.add(Triple.create(cell, REST, list));
          list = cell;
        }
        yield list;
      }
      default -> nodes[random.nextInt(nodes.length)];
    };
  }
}
