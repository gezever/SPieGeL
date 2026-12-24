package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.QueryCatalogue;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("NFR-SEC-04: a resource enters a query as a term only")
class QueryBindingTest {

  private static final SpResource RESOURCE =
      new SpResource(
          "https://data.example.org", "/id", "o'x", "https://d.example/", false, Map.of(), "t/e");

  @Test
  void fillsIn() {
    assertThat(bind("CONSTRUCT { ?resource ?p $resource } WHERE { ?resourceful ?p 'it''s' }"))
        .isEqualTo(
            "CONSTRUCT { <https://data.example.org/id/o'x> ?p <https://data.example.org/id/o'x> }"
                + " WHERE { ?resourceful ?p 'it''s' }");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "# the resource's own triples: ?resource\nCONSTRUCT { ?resource ?p ?o } WHERE {}",
        "CONSTRUCT { ?resource <http://x/#y> 'a # b' } WHERE { FILTER (1 < 2) ?resource ?p \"'\" }",
        "CONSTRUCT { ?resource ?p ?o ; ex:driver\\'s ?q } WHERE { ?resource ?p 'x' }",
        "CONSTRUCT { ?resource ?p \"a \\\" b\" , '''a ' b''' } WHERE { ?resource ?p ?o }"
      })
  @DisplayName("Quotes and comments elsewhere in a query do no harm")
  void allowsQuotesElsewhere(String query) {
    assertThat(bind(query)).contains("<https://data.example.org/id/o'x> ?p");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "'?resource'",
        "\"about $resource\"",
        "'''long ' ?resource'''",
        "\"\"\"long \" ?resource\"\"\"",
        "<http://x/?resource>",
        "ex:a\\#b, '?resource'"
      })
  @DisplayName("AC-4.9: a query that uses it inside a string or an IRI cannot be used")
  void refusesInsideQuotes(String term) {
    assertThatIllegalStateException()
        .isThrownBy(() -> bind("CONSTRUCT { ?resource ?p " + term + " } WHERE {}"))
        .withMessageContaining("t/e")
        .withMessageNotContaining("CONSTRUCT");
  }

  @Test
  @DisplayName("The default query can be used")
  void defaultQuery() {
    assertThat(QueryCatalogue.defaultQueries()).allSatisfy(query -> bind(query));
  }

  private static String bind(String query) {
    return SparqlEndpointRepository.bind(query, RESOURCE, new Profile("full"));
  }
}
