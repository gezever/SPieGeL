package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.Fragments;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Story 3 of feature 010: which endpoints describe a document with its hash URIs. */
class VocabularySettingsTest {

  private static final String DOCUMENT =
      "vocabulary: { kind: document, path: \"/ns/{m}\", resource: \"{base}/id/ontology/{m}\"%s }";
  private static final String QUERY =
      ", profiles: { full: { queries: [ \"CONSTRUCT WHERE { ?resource ?p ?document }\" ] } }";

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      value = {
        "``, NONE",
        "`, describes: resource`, NONE",
        "`, describes: document-and-fragments`, DEFAULT_QUERY",
      })
  @DisplayName("AC-3.1, AC-3.6 the terms are only fetched if the configuration says so")
  void readsSetting(String setting, Fragments expected) throws IOException {
    var result = map(DOCUMENT.formatted(setting));

    assertThat(result.violations()).isEmpty();
    assertThat(fragments(result)).isEqualTo(expected);
  }

  @Test
  @DisplayName("AC-3.3 an endpoint with its own queries fetches the terms itself")
  void leavesOwnQueries() throws IOException {
    String setting = ", describes: document-and-fragments";

    assertThat(fragments(map(DOCUMENT.formatted(setting + QUERY))))
        .isEqualTo(Fragments.OWN_QUERIES);
    assertThat(fragments(map(DOCUMENT.formatted(QUERY)))).isEqualTo(Fragments.NONE);
  }

  @Test
  @DisplayName("AC-3.5 another value is refused, with the endpoint and the reason")
  void refusesOtherValue() {
    assertThatThrownBy(() -> map(DOCUMENT.formatted(", describes: everything")))
        .hasStackTraceContaining("spiegel.tenants.example.endpoints.vocabulary.describes")
        .hasStackTraceContaining("everything");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "kind: redirect, path: \"/id/{m}\", location: \"/ns/{m}\" | a redirect endpoint",
        "kind: sparql, path: /sparql | a SPARQL endpoint"
      })
  @DisplayName("AC-3.5 another kind of endpoint does not have the setting")
  void refusesOtherKinds(String endpoint, String kind) throws IOException {
    for (String value : new String[] {"resource", "document-and-fragments"}) {
      var result = map("other: { %s, describes: %s }".formatted(endpoint, value));

      assertThat(result.violations())
          .containsExactly("endpoint 'other' of tenant 'example': " + kind + " has no describes");
    }
  }

  private static Fragments fragments(ConfigurationMapper.Result result) {
    return result.dataSources().getFirst().queries().get("example.vocabulary").fragments();
  }

  private static ConfigurationMapper.Result map(String endpoint) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          data-sources: { store: { kind: sparql, url: "http://localhost:1/sparql" } }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              endpoints:
        """
            + endpoint.indent(8));
  }
}
