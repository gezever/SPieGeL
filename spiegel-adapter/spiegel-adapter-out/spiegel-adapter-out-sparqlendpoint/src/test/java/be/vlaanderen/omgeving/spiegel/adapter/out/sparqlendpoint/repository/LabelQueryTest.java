package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.apache.jena.query.QueryFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LabelQueryTest {

  @Test
  @DisplayName("FR-3 of feature 005: one query for all terms")
  void asksForAllTerms() {
    String query = LabelQuery.of(List.of("https://example.org/a", "urn:example:é"));

    assertThat(QueryFactory.create(query).isConstructType()).isTrue();
    assertThat(query).contains("VALUES ?term { <https://example.org/a> <urn:example:é> }");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://example.org/> } } #",
        "https://example.org/a b",
        "https://example.org/a\nb",
        "https://example.org/\\u003E",
        "https://example.org/{a}",
        "relative",
        ""
      })
  @DisplayName("NFR-SEC-04 an IRI from the data cannot change the query")
  void refusesWhatIsNoIri(String term) {
    assertThat(LabelQuery.isUsable(term)).isFalse();
    assertThatThrownBy(() -> LabelQuery.of(List.of(term)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
