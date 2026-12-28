package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import java.nio.charset.StandardCharsets;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What {@link JsonLdWriter} wrote, read in the two ways of its users: as JSON and as RDF. */
final class JsonLdDocument {

  static final String CONTEXT_URL = "https://data.example.org/context/v1.0.jsonld";

  /** Refuses a key that is there twice, which other readers would not notice. */
  private static final JsonMapper JSON =
      JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

  private final String text;

  JsonLdDocument(byte[] body) {
    text = new String(body, StandardCharsets.UTF_8);
  }

  JsonNode json() {
    return JSON.readTree(text);
  }

  /** The object at a place in {@code @graph}. */
  JsonNode object(int index) {
    return json().get("@graph").get(index);
  }

  /**
   * The triples that a standard JSON-LD processor finds.
   *
   * @param context the content of the file at {@link #CONTEXT_URL}
   */
  Graph graph(String context) {
    json(); // for the check on keys
    String content = JSON.readTree(context).get("@context").toString();
    String document = text.replace('"' + CONTEXT_URL + '"', content);
    Graph graph = GraphFactory.createDefaultGraph();
    RDFParser.fromString(document, Lang.JSONLD)
        // Unusual IRIs give warnings, which are of no interest here
        .errorHandler(ErrorHandlerFactory.errorHandlerNoLogging)
        .parse(graph);
    return graph;
  }

  @Override
  public String toString() {
    return text;
  }
}
