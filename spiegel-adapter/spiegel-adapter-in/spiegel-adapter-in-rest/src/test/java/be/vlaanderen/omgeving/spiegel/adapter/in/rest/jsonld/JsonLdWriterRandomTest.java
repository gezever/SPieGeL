package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.XSD;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Writes graphs that nobody would think of, and compares what a standard processor reads. A failure
 * names its seed, with which {@link #random} gives the same graph again.
 */
class JsonLdWriterRandomTest {

  private static final int GRAPHS = 4_000;
  private static final int MAX_REPEATED = 20;

  private static final String NS = "https://data.example.org/ns/example#";
  private static final String ID = "https://data.example.org/id/";
  private static final Node RESOURCE = NodeFactory.createURI(ID + "x");
  private static final Node LINK = NodeFactory.createURI(NS + "link");
  private static final Node OTHER = NodeFactory.createURI(NS + "other");

  private static final String CONTEXT =
      """
      {"@context": {
        "id": "@id",
        "type": {"@id": "@type", "@container": "@set"},
        "ex": "https://data.example.org/ns/example#",
        "xsd": "http://www.w3.org/2001/XMLSchema#",
        "C1": "ex:C1",
        "link": {"@id": "ex:link", "@type": "@id", "@container": "@set"},
        "label": {"@id": "ex:label", "@container": ["@language", "@set"]},
        "getal": {"@id": "ex:getal", "@type": "xsd:integer"},
        "tekst": {"@id": "ex:tekst"}
      }}
      """;

  private final JsonLdWriter withContext =
      new JsonLdWriter(JsonLdContext.parse(CONTEXT), JsonLdDocument.CONTEXT_URL);
  private final JsonLdWriter withoutContext = new JsonLdWriter();

  @Test
  @DisplayName("AC-3.1 to AC-3.3 a standard processor finds the same triples in random graphs")
  void keepsRandomGraphs() {
    for (int seed = 0; seed < GRAPHS; seed++) {
      Graph graph = random(new Random(seed));
      for (JsonLdWriter writer : new JsonLdWriter[] {withContext, withoutContext}) {
        assertKept(writer, graph, MAX_REPEATED, "seed " + seed);
      }
    }
  }

  @Test
  @DisplayName("AC-3.4 the document stays bounded when 2 to the power 1,500 paths lead to a node")
  void boundsManyPaths() {
    Graph graph = GraphFactory.createDefaultGraph();
    Node from = RESOURCE;
    for (int i = 0; i < 1_500; i++) {
      Node left = NodeFactory.createURI(ID + "left/" + i);
      Node right = NodeFactory.createURI(ID + "right/" + i);
      Node to = NodeFactory.createURI(ID + "to/" + i);
      graph.add(from, LINK, left);
      graph.add(from, LINK, right);
      graph.add(left, LINK, to);
      graph.add(right, LINK, to);
      from = to;
    }

    // Only the length, because Surefire cannot report a failure with the document in it, and then
    // counts the test as passed
    assertThat(assertKept(withContext, graph, 10_000, "many paths").length()).isLessThan(2_000_000);
  }

  @Test
  @DisplayName("AC-3.4 a chain of 9,000 levels and a list of 4,500 members")
  void writesLongChains() {
    Graph chain = GraphFactory.createDefaultGraph();
    Node from = RESOURCE;
    for (int i = 0; i < 9_000; i++) {
      Node to = NodeFactory.createBlankNode();
      chain.add(from, LINK, to);
      from = to;
    }
    // At the end, so that it concerns every level
    Node[] members = new Node[4_500];
    Arrays.setAll(members, i -> NodeFactory.createLiteralString("member " + i));
    chain.add(from, OTHER, list(chain, members));

    assertKept(withContext, chain, 10_000, "chain");
  }

  private static String assertKept(JsonLdWriter writer, Graph graph, int maxRepeated, String name) {
    JsonLdDocument document =
        new JsonLdDocument(writer.write(graph, List.of(RESOURCE.getURI()), maxRepeated));
    assertThat(document.graph(CONTEXT).isIsomorphicWith(graph)).as(name).isTrue();
    // Feature 010: also when every resource has an object of its own
    JsonLdDocument apart =
        new JsonLdDocument(writer.write(graph, List.of(RESOURCE.getURI()), ID, maxRepeated));
    assertThat(apart.graph(CONTEXT).isIsomorphicWith(graph)).as(name + ", apart").isTrue();
    return document.toString();
  }

  /** Adds a list, and returns the node with which it starts. */
  private static Node list(Graph graph, Node... members) {
    Node list = RDF.nil.asNode();
    for (int i = members.length - 1; i >= 0; i--) {
      Node node = NodeFactory.createBlankNode();
      graph.add(node, RDF.first.asNode(), members[i]);
      graph.add(node, RDF.rest.asNode(), list);
      list = node;
    }
    return list;
  }

  /** A small graph with many circles, shared blank nodes, lists, faulty lists and clashes. */
  private static Graph random(Random random) {
    Graph graph = GraphFactory.createDefaultGraph();
    Node[] nodes = new Node[2 + random.nextInt(9)];
    nodes[0] = RESOURCE;
    for (int i = 1; i < nodes.length; i++) {
      nodes[i] =
          switch (random.nextInt(12)) {
            case 0, 1, 2, 3 -> NodeFactory.createURI(ID + i);
            case 4 -> NodeFactory.createURI((random.nextInt(4) == 0 ? "ex:" : "urn:") + i);
            default -> NodeFactory.createBlankNode();
          };
    }
    String[] predicates = {"link", "label", "getal", "tekst", "other"};
    graph.add(RESOURCE, OTHER, NodeFactory.createLiteralString("at least one"));
    for (int i = random.nextInt(18); i >= 0; i--) {
      Node predicate = NodeFactory.createURI(NS + predicates[random.nextInt(predicates.length)]);
      Node any = nodes[random.nextInt(nodes.length)];
      Node object =
          switch (random.nextInt(14)) {
            case 0 ->
                NodeFactory.createLiteralLang("é\"\n" + i, random.nextBoolean() ? "nl" : "en-GB");
            case 1 -> NodeFactory.createLiteralString("ex:" + i);
            case 2 -> typed("0" + i, XSD.integer.getURI());
            case 3 -> typed("x", NS + "datatype");
            case 4 -> RDF.nil.asNode();
            case 5 -> list(graph, any, NodeFactory.createLiteralString("m" + i));
            case 6 -> {
              // A list with a mistake, or one that something else also refers to
              Node list = list(graph, any);
              graph.add(random.nextBoolean() ? list : any, RDF.rest.asNode(), list);
              yield list;
            }
            case 7 -> {
              predicate = RDF.type.asNode();
              yield switch (random.nextInt(8)) {
                case 0, 1 -> any;
                case 2 -> list(graph, any, NodeFactory.createLiteralString("t" + i));
                default -> NodeFactory.createURI(NS + "C" + random.nextInt(3));
              };
            }
            default -> any;
          };
      graph.add(nodes[random.nextInt(nodes.length)], predicate, object);
    }
    graph.getPrefixMapping().setNsPrefix("ex", NS).setNsPrefix("xsd", XSD.getURI());
    return graph;
  }

  private static Node typed(String text, String datatype) {
    return NodeFactory.createLiteralDT(text, TypeMapper.getInstance().getSafeTypeByName(datatype));
  }
}
