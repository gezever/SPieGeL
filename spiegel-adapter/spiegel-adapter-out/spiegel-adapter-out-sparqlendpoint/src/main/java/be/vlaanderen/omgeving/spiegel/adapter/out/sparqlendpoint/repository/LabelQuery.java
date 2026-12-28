package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import java.util.Collection;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Makes the query for the labels of terms, such as properties (ADR 0021). */
final class LabelQuery {

  /** An absolute IRI, without the characters that could end one in a query (NFR-SEC-04). */
  private static final Pattern IRI =
      Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*:[^\\x00-\\x20<>\"{}|^`\\\\]+");

  private LabelQuery() {}

  /** Whether a term can be in the query. Its IRI comes from the data, which can hold anything. */
  static boolean isUsable(String term) {
    return IRI.matcher(term).matches();
  }

  /**
   * Makes the query.
   *
   * @param terms IRIs for which {@link #isUsable} holds
   */
  static String of(Collection<String> terms) {
    if (!terms.stream().allMatch(LabelQuery::isUsable)) {
      throw new IllegalArgumentException("Not an IRI");
    }
    return """
        PREFIX dct: <http://purl.org/dc/terms/>
        PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
        PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
        CONSTRUCT { ?term ?kind ?label }
        WHERE {
          VALUES ?term { %s }
          ?term ?kind ?label .
          FILTER (?kind IN (rdfs:label, skos:prefLabel, dct:title) && isLiteral(?label))
        }
        """
        .formatted(terms.stream().map(term -> "<" + term + ">").collect(Collectors.joining(" ")));
  }
}
