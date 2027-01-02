package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Feature 013: links that stay in the environment. */
class LinkTargetTest {

  private static final LinkTarget TARGET =
      new LinkTarget("https://data.example.org", "https://test.example.org/sub");

  @ParameterizedTest
  @CsvSource({
    "https://data.example.org/id/product/5, https://test.example.org/sub/id/product/5",
    "https://data.example.org/ns/x#Term, https://test.example.org/sub/ns/x#Term",
    "https://data.example.org/a?b=c&d=https://data.example.org/e,"
        + " https://test.example.org/sub/a?b=c&d=https://data.example.org/e",
    "https://data.example.org?a=b, https://test.example.org/sub?a=b",
    "https://data.example.org#a, https://test.example.org/sub#a",
    "https://data.example.org/, https://test.example.org/sub/",
    "https://data.example.org, https://test.example.org/sub",
    "https://data.example.org/é%2F, https://test.example.org/sub/é%2F"
  })
  @DisplayName("AC-1.1 a link leads to the same path, query and fragment below the base")
  void staysInEnvironment(String iri, String href) {
    Name name = Name.of(NodeFactory.createURI(iri), Text.plain("label"), TARGET);

    assertThat(name.href()).isEqualTo(href);
    assertThat(name.iri()).isEqualTo(iri);
    assertThat(name.title()).isEqualTo(iri);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://data.example.org.other.example/id/5",
        "https://data.example.org:8443/id/5",
        "https://data.example.org@other.example/id/5",
        "http://data.example.org/id/5",
        "https://other.example/https://data.example.org/id/5",
        "https://data.example.or"
      })
  @DisplayName("AC-1.3 an IRI that only looks like it is its own link")
  void leavesOthers(String iri) {
    Name name = Name.of(NodeFactory.createURI(iri), Text.plain("label"), TARGET);

    assertThat(name.href()).isEqualTo(iri);
    assertThat(name.title()).isNull();
  }

  @Test
  @DisplayName("AC-1.1 what is in this environment already is not changed again")
  void leavesOwnAddresses() {
    var below = new LinkTarget("https://example.org", "https://example.org/test");

    assertThat(below.of("https://example.org/id/5")).isEqualTo("https://example.org/test/id/5");
    assertThat(below.of("https://example.org/test/doc/5"))
        .isEqualTo("https://example.org/test/doc/5");
  }

  @Test
  @DisplayName("AC-1.1 the IRIs in the data can also be below the base")
  void changesIrisBelowBase() {
    var above = new LinkTarget("https://example.org/production", "https://example.org");

    assertThat(above.of("https://example.org/production/id/5"))
        .isEqualTo("https://example.org/id/5");
    assertThat(above.of("https://example.org/id/5")).isEqualTo("https://example.org/id/5");
  }
}
