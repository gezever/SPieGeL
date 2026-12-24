package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Problems.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Story 3: choose the format")
class FormatTest {

  private static final String DATA =
      Rdf.PREFIXES
          + """
          PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
          :42 a ex:Organisation ; rdfs:label "Forty-two"@en, "Twee\u00ebnveertig"@nl ;
            ex:size 3 ; ex:ratio 1.50 ; ex:estimate 1.0E3 ; ex:open true ;
            ex:text "a <b> & \\"c\\"\\n" ; ex:founded "2026-01-01"@@DATE@@ ;
            ex:list ( 1 "two" :7 ) ; ex:address [ ex:street "Street" ; ex:geo [ ex:x 1 ] ] .
          :43 <https://example.org/ns/eigenschap/123> "no XML name" .
          :44 rdfs:label "no XML character \\u0001" .
          """
              .replace("@@DATE@@", "^^xsd:date");

  private static StubStore store;
  private static RunningSpiegel spiegel;

  @BeforeAll
  static void start() {
    store = new StubStore(DATA);
    spiegel =
        RunningSpiegel.start(
            """
            spiegel:
              data-sources:
                store: { kind: sparql, url: "%s" }
              tenants:
                example:
                  base: https://data.example.org
                  default-data-source: store
            """
                .formatted(store.url()));
  }

  @AfterAll
  static void stop() {
    spiegel.close();
    store.close();
  }

  @BeforeEach
  void reset() {
    store.reset();
  }

  @ParameterizedTest
  @CsvSource({
    "text/turtle, ttl",
    "application/n-triples, nt",
    "application/rdf+xml, rdf",
    "application/ld+json, jsonld",
    "application/rdf+json, rj"
  })
  @DisplayName("AC-3.1, AC-3.2: each format, by Accept and by suffix, holds the same graph")
  void everyFormat(String mediaType, String suffix) {
    Graph expected = Rdf.parse(spiegel.get("/doc/organisatie/42.nt"));
    var byAccept = spiegel.get("/doc/organisatie/42", "Accept", mediaType);
    var bySuffix = spiegel.get("/doc/organisatie/42." + suffix, "Accept", "text/html");

    for (var response : List.of(byAccept, bySuffix)) {
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(contentType(response)).isEqualTo(mediaType);
      assertThat(Rdf.parse(response).isIsomorphicWith(expected)).isTrue();
    }
    assertThat(expected.size()).isGreaterThan(15);
  }

  @Test
  @DisplayName("AC-3.3: _format wins from Accept")
  void formatParameter() {
    assertFormat("/doc/organisatie/42?_format=nt", "text/turtle", "application/n-triples");
  }

  @Test
  @DisplayName("AC-3.4: Turtle without a preference")
  void turtleByDefault() {
    assertThat(contentType(spiegel.get("/doc/organisatie/42"))).isEqualTo("text/turtle");
    assertFormat("/doc/organisatie/42", "*/*", "text/turtle");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "application/ld+json;q=0.5, text/turtle;q=0.9 | text/turtle",
        "application/rdf+xml, application/ld+json | application/ld+json",
        "application/rdf+json, application/rdf+xml | application/rdf+xml",
        "application/ld+json; profile=\"http://www.w3.org/ns/json-ld#compacted\""
            + " | application/ld+json",
        "text/html, application/xhtml+xml, */*;q=0.1 | text/turtle"
      })
  @DisplayName("AC-3.5, AC-3.6, AC-3.16: quality first, then SPieGeL's order; parameters ignored")
  void negotiates(String accept, String expected) {
    assertFormat("/doc/organisatie/42", accept, expected);
  }

  @Test
  @DisplayName("AC-3.7, AC-3.9: a negotiated response has Vary, Content-Location and Link")
  void negotiatedHeaders() {
    var response = spiegel.get("/doc/organisatie/42?a=b", "Accept", "application/ld+json");

    assertThat(response.headers().allValues("Vary")).containsExactly("Accept");
    assertThat(response.headers().firstValue("Content-Location"))
        .hasValue("https://data.example.org/doc/organisatie/42.jsonld");
    assertAlternates(response);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/doc/organisatie/42.ttl", "/doc/organisatie/42?_format=ttl"})
  @DisplayName("AC-3.8, AC-3.9: a format-specific URL has only Link")
  void formatSpecificHeaders(String path) {
    var response = spiegel.get(path);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Vary")).isEmpty();
    assertThat(response.headers().firstValue("Content-Location")).isEmpty();
    assertAlternates(response);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/doc/organisatie/42",
        "/doc/organisatie/42.rdf",
        "/id/organisatie/42",
        "/doc/organisatie/999",
        "/unknown"
      })
  @DisplayName("AC-3.10: HEAD gives the status and headers of GET, without a body")
  void head(String path) {
    var get = spiegel.get(path);
    var head = spiegel.send("HEAD", path);

    assertThat(head.statusCode()).isEqualTo(get.statusCode());
    assertThat(comparable(head)).isEqualTo(comparable(get));
    assertThat(head.body()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/html", "application/json", "text/turtle;q=0"})
  @DisplayName("AC-3.11: nothing acceptable gives 406, without a query")
  void notAcceptable(String accept) {
    var response = spiegel.get("/doc/organisatie/42", "Accept", accept);

    assertProblem(response, 406, "not-acceptable");
    assertThat(response.headers().allValues("Vary")).containsExactly("Accept");
    assertThat(store.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-3.12: an unknown _format gives 406, which does not depend on Accept")
  void unknownFormat() {
    var response = spiegel.get("/doc/organisatie/42?_format=xyz");

    assertProblem(response, 406, "not-acceptable");
    assertThat(response.headers().firstValue("Vary")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/doc/organisatie/42.ttl?_format=nt",
        "/doc/organisatie/42?_format=ttl&_format=nt",
        "/doc/organisatie/42?_format=%zz"
      })
  @DisplayName("AC-3.13: formats that disagree give 400")
  void disagreement(String path) {
    assertThat(spiegel.raw(path, "localhost"))
        .startsWith("HTTP/1.1 400")
        .contains("problem/invalid-request");
  }

  @Test
  @DisplayName("AC-3.13: a suffix and a _format that agree are fine")
  void agreement() {
    assertThat(spiegel.get("/doc/organisatie/42.ttl?_format=ttl").statusCode()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(strings = {"43", "44"})
  @DisplayName("AC-3.14: RDF/XML asked for explicitly but impossible gives 406 with a detail")
  void notExpressible(String id) {
    var bySuffix = spiegel.get("/doc/organisatie/" + id + ".rdf");
    var byParameter = spiegel.get("/doc/organisatie/" + id + "?_format=rdf");
    var byAccept = spiegel.get("/doc/organisatie/" + id, "Accept", "application/rdf+xml");

    for (var response : List.of(bySuffix, byParameter, byAccept)) {
      assertProblem(response, 406, "not-acceptable");
      assertThat(response.body())
          .contains("\"detail\":\"The description cannot be expressed in RDF/XML.\"")
          .doesNotContain("<rdf");
    }
    assertThat(bySuffix.headers().firstValue("Vary")).isEmpty();
    assertThat(byAccept.headers().firstValue("Vary")).hasValue("Accept");
  }

  @Test
  @DisplayName("AC-3.15: RDF/XML negotiated but impossible gives the next acceptable format")
  void fallsBack() {
    var response =
        spiegel.get("/doc/organisatie/43", "Accept", "application/rdf+xml, text/turtle;q=0.5");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(contentType(response)).isEqualTo("text/turtle");
    assertThat(response.headers().firstValue("Content-Location"))
        .hasValue("https://data.example.org/doc/organisatie/43.ttl");
  }

  @Test
  @DisplayName("AC-3.17: an Accept header that cannot be parsed gives 400")
  void unreadableAccept() {
    assertProblem(
        spiegel.get("/doc/organisatie/42", "Accept", "text/turtle;q=abc"), 400, "invalid-request");
  }

  private static void assertFormat(String path, String accept, String expected) {
    var response = spiegel.get(path, "Accept", accept);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(contentType(response)).isEqualTo(expected);
  }

  private static void assertAlternates(HttpResponse<String> response) {
    String document = "<https://data.example.org/doc/organisatie/42";
    assertThat(response.headers().allValues("Link"))
        .containsExactlyInAnyOrder(
            document + ".ttl>; rel=\"alternate\"; type=\"text/turtle\"",
            document + ".jsonld>; rel=\"alternate\"; type=\"application/ld+json\"",
            document + ".nt>; rel=\"alternate\"; type=\"application/n-triples\"",
            document + ".rdf>; rel=\"alternate\"; type=\"application/rdf+xml\"",
            document + ".rj>; rel=\"alternate\"; type=\"application/rdf+json\"");
  }

  private static String contentType(HttpResponse<String> response) {
    return response.headers().firstValue("Content-Type").orElseThrow();
  }

  /** Without the date, and without the length, which HEAD may leave out (RFC 9110, 9.3.2). */
  private static Map<String, List<String>> comparable(HttpResponse<String> response) {
    Map<String, List<String>> headers = new TreeMap<>(response.headers().map());
    headers.keySet().removeAll(List.of("date", "content-length", "transfer-encoding"));
    return headers;
  }
}
