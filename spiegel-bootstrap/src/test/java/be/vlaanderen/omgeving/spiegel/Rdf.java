package be.vlaanderen.omgeving.spiegel;

import java.net.http.HttpResponse;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;

/** Reads RDF in tests. */
final class Rdf {

  static final String PREFIXES =
      """
      PREFIX : <https://data.example.org/id/organisatie/>
      PREFIX doc: <https://data.example.org/doc/organisatie/>
      PREFIX ex: <https://example.org/ns/>
      PREFIX dct: <http://purl.org/dc/terms/>
      PREFIX foaf: <http://xmlns.com/foaf/0.1/>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
      """;

  private Rdf() {}

  static Graph turtle(String turtle) {
    return RDFParser.fromString(PREFIXES + turtle, Lang.TURTLE).toGraph();
  }

  static Graph parse(HttpResponse<String> response) {
    String contentType = response.headers().firstValue("Content-Type").orElseThrow();
    return RDFParser.fromString(response.body(), RDFLanguages.contentTypeToLang(contentType))
        .toGraph();
  }
}
