package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Sparql;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * Says what a SPARQL endpoint can do, with the vocabulary of SPARQL 1.1 Service Description. All of
 * it comes from the configuration, so it can be read while the data source is down.
 */
final class ServiceDescription {

  private static final String SD = "http://www.w3.org/ns/sparql-service-description#";
  private static final String SHACL = "http://www.w3.org/ns/shacl#";
  private static final String FORMATS = "http://www.w3.org/ns/formats/";

  private ServiceDescription() {}

  /**
   * @param url the public URL of the endpoint
   * @param graphFormats the formats for the result of a query for a graph
   */
  static Graph of(String url, Sparql endpoint, List<Format> graphFormats) {
    Graph graph = GraphFactory.createDefaultGraph();
    graph
        .getPrefixMapping()
        .setNsPrefix("sd", SD)
        .setNsPrefix("sh", SHACL)
        .setNsPrefix("formats", FORMATS)
        .setNsPrefix("rdfs", RDFS.getURI())
        .setNsPrefix("xsd", XSDDatatype.XSD + "#");
    Node service = NodeFactory.createURI(url);
    graph.add(service, RDF.type.asNode(), iri(SD, "Service"));
    graph.add(service, iri(SD, "endpoint"), service);
    graph.add(service, iri(SD, "supportedLanguage"), iri(SD, "SPARQL11Query"));
    Stream.concat(
            Stream.of(ResultFormat.values()).map(ServiceDescription::name),
            graphFormats.stream().map(ServiceDescription::name).filter(Objects::nonNull))
        .forEach(name -> graph.add(service, iri(SD, "resultFormat"), iri(FORMATS, name)));
    // The standard has no term for this
    graph.add(
        service,
        RDFS.comment.asNode(),
        NodeFactory.createLiteralLang(
            "A result has at most %d rows or triples. If there are more, the response has a link to %s with the relation 'type'."
                .formatted(endpoint.maxResults(), QueryResult.INCOMPLETE),
            "en"));
    endpoint
        .prefixes()
        .forEach(
            (prefix, namespace) -> {
              Node declaration = NodeFactory.createBlankNode();
              graph.add(service, iri(SHACL, "declare"), declaration);
              graph.add(declaration, iri(SHACL, "prefix"), NodeFactory.createLiteralString(prefix));
              graph.add(
                  declaration,
                  iri(SHACL, "namespace"),
                  NodeFactory.createLiteralDT(namespace, XSDDatatype.XSDanyURI));
            });
    return graph;
  }

  private static Node iri(String namespace, String name) {
    return NodeFactory.createURI(namespace + name);
  }

  /** The name of a format in the list of W3C. */
  private static String name(ResultFormat format) {
    return "SPARQL_Results_" + format.name();
  }

  /** The same for a graph, or {@code null} for a format that is not in the list. */
  private static String name(Format format) {
    return switch (format) {
      case TURTLE -> "Turtle";
      case JSON_LD -> "JSON-LD";
      case N_TRIPLES -> "N-Triples";
      case RDF_XML -> "RDF_XML";
      case RDF_JSON -> "RDF_JSON";
      case HTML, JSON -> null;
    };
  }
}
