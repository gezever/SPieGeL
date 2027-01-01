package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.DataVersionReader;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Which answers of a data source hold a version (feature 002, FR-2; ADR 0033, decision 1). */
class DataVersionReaderTest {

  private static final String JSON = "application/sparql-results+json";
  private static final String XML = "application/sparql-results+xml";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static Stream<Arguments> versions() {
    return Stream.of(
        Arguments.of(JSON, rows("{'v': {'type': 'literal', 'value': 'r 1'}}"), "r 1"),
        Arguments.of(
            JSON + ";charset=UTF-8",
            rows(
                "{'v': {'type': 'literal', 'value': '01', 'datatype':"
                    + " 'http://www.w3.org/2001/XMLSchema#integer'}}"),
            "01"),
        Arguments.of(
            JSON,
            rows("{'w': {'type': 'uri', 'value': 'https://example.org/r/1'}}"),
            "https://example.org/r/1"),
        Arguments.of(
            XML,
            "<sparql xmlns=\"http://www.w3.org/2005/sparql-results#\"><head><variable name=\"v\"/>"
                + "</head><results><result><binding name=\"v\"><literal>r2</literal></binding>"
                + "</result></results></sparql>",
            "r2"));
  }

  @ParameterizedTest
  @MethodSource("versions")
  @DisplayName("ADR 0033 the version is the text of a literal or an IRI")
  void readsVersion(String type, String body, String version) {
    STORE.setVersionAnswer(200, type, body);

    assertThat(read()).isEqualTo(version);
  }

  static Stream<Arguments> failures() {
    String literal = "{'type': 'literal', 'value': 'secret-1'}";
    return Stream.of(
        Arguments.of(JSON, rows(""), "no row"),
        Arguments.of(
            JSON, rows("{'v': " + literal + "}, {'v': " + literal + "}"), "more than one row"),
        Arguments.of(JSON, rows("{}"), "a row without exactly one value"),
        Arguments.of(
            JSON,
            rows("{'v': " + literal + ", 'w': " + literal + "}"),
            "a row without exactly one value"),
        Arguments.of(
            JSON,
            rows("{'v': {'type': 'bnode', 'value': 'secret'}}"),
            "a value that is neither a literal nor an IRI"),
        Arguments.of(JSON, "{\"head\": {}, \"boolean\": true}", "Exception"),
        Arguments.of(JSON, "secret {", "Exception"),
        Arguments.of(JSON, " ".repeat(70_000), "an answer that is too long"),
        Arguments.of("text/html", "secret", "a content type that cannot be used"),
        Arguments.of("text/turtle", "", "a content type that cannot be used"));
  }

  @ParameterizedTest
  @MethodSource("failures")
  @DisplayName(
      "AC-6.4 any other answer is a failure, which quotes neither the answer nor the query")
  void refusesOtherAnswers(String type, String body, String reason) {
    STORE.setVersionAnswer(200, type, body);

    assertThatThrownBy(DataVersionReaderTest::read)
        .isInstanceOf(SourceFailedException.class)
        .hasMessageStartingWith("Data source 'store' failed for the data version of tenant 'x': ")
        .hasMessageContaining(reason)
        .hasMessageNotContainingAny("secret", "SELECT");
  }

  private static String read() {
    var dataSource =
        new SparqlEndpointConfiguration(
            "store",
            Map.of(
                AccessLevel.PUBLIC,
                new SourceAccess(URI.create(STORE.base() + "/versioned"), null)),
            Duration.ofSeconds(5),
            new PoolConfiguration(1, 0, Duration.ofSeconds(1)),
            Map.of(),
            new PoolConfiguration(1, 0, Duration.ofSeconds(1)),
            Map.of());
    return new DataVersionReader(dataSource, "x", "SELECT ?v WHERE { }").read();
  }

  private static String rows(String rows) {
    return "{'head': {'vars': ['v', 'w']}, 'results': {'bindings': [%s]}}"
        .formatted(rows)
        .replace('\'', '"');
  }
}
