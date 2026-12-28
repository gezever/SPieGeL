package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.json.JSONException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stories 1 to 4 and 6 of feature 003: JSON-LD in one shape, and the contexts to which it refers.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:json-ld.yml")
@ExtendWith(OutputCaptureExtension.class)
class JsonLdTest {

  private static final String CONTEXT = "https://data.example.org/context/v1.0.jsonld";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  @LocalServerPort private int port;
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
  }

  @Test
  @DisplayName("AC-1.1 to AC-1.5, AC-2.1 to AC-2.3 the example of the specification")
  void writesExample() throws JSONException {
    String expected =
        """
        {
          "@context": "https://data.example.org/context/v1.0.jsonld",
          "@graph": [
            {
              "id": "https://data.example.org/id/bedrijf/42",
              "type": ["Organisatie"],
              "label": { "nl": ["Voorbeeldbedrijf"], "en": ["Example company"] },
              "adres": [
                { "type": ["Adres"], "postcode": ["1000"] }
              ],
              "partner": [
                {
                  "id": "https://data.example.org/id/bedrijf/7",
                  "type": ["Organisatie"],
                  "label": { "@none": ["Zeven"] }
                },
                { "id": "https://other.example/8" }
              ],
              "werknemers": ["42"],
              "ex:werknemers": ["ongeveer veertig"],
              "page": [
                {
                  "id": "https://data.example.org/doc/bedrijf/42",
                  "primaryTopic": [{ "id": "https://data.example.org/id/bedrijf/42" }]
                }
              ]
            },
            {
              "id": "https://data.example.org/id/installatie/1",
              "exploitant": [{ "id": "https://data.example.org/id/bedrijf/42" }]
            }
          ]
        }
        """;

    var response = http.get("/doc/bedrijf/42", "Accept", "application/ld+json");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "Content-Type")).isEqualTo("application/ld+json");
    // The order of values can differ, but the resource is the first object
    JSONAssert.assertEquals(expected, response.body(), JSONCompareMode.NON_EXTENSIBLE);
    assertThat(json(response).at("/@graph/0/id").stringValue())
        .isEqualTo("https://data.example.org/id/bedrijf/42");
    assertSameAsTurtle("/doc/bedrijf/42");
  }

  @Test
  @DisplayName("AC-1.1 there is an array for one object too")
  void alwaysHasArray() {
    JsonNode graph = json(http.get("/doc/vorm/een.jsonld")).get("@graph");

    assertThat(graph.isArray()).isTrue();
    assertThat(graph.size()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-1.5 an incomplete description has its mark on the document")
  void marksIncompleteDescription() {
    var response = http.get("/incomplete/doc/bedrijf/42.jsonld");

    assertThat(json(response).at("/@graph/0/page/0/type/0").stringValue())
        .isEqualTo("https://w3id.org/spiegel/ns#IncompleteDescription");
  }

  @Test
  @DisplayName("AC-1.6 a list is one object with its members in order")
  void writesList() throws JSONException {
    JSONAssert.assertEquals(
        "{\"ex:stappen\": [{\"@list\": [\"een\", \"twee\", \"drie\"]}]}",
        json(http.get("/doc/vorm/lijst.jsonld")).at("/@graph/0").toString(),
        JSONCompareMode.STRICT_ORDER);
  }

  @Test
  @DisplayName("AC-2.4, AC-2.6 numbers are text as in the data; other names have a prefix")
  void keepsNumbers() {
    JsonNode object = json(http.get("/doc/vorm/tekst.jsonld")).at("/@graph/0");

    assertThat(object.get("werknemers").toString()).isEqualTo("[\"01\"]");
    assertThat(object.get("ex:bedrag").toString())
        .isEqualTo("[{\"@value\":\"1.10\",\"@type\":\"xsd:decimal\"}]");
  }

  @Test
  @DisplayName("AC-2.5 several values for a term that has one give an array, and one warning")
  void warnsForSeveralValues(CapturedOutput output) {
    assertThat(json(http.get("/older/doc/vorm/een.jsonld")).at("/@graph/0/sinds").toString())
        .isEqualTo("\"2026-01-01\"");
    assertThat(output).doesNotContain("The term 'sinds'");

    http.get("/older/doc/vorm/meer.jsonld");
    assertThat(json(http.get("/older/doc/vorm/meer.jsonld")).at("/@graph/0/sinds").size())
        .isEqualTo(2);

    assertThat(output.toString().split("The term 'sinds'")).hasSize(2);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/doc/vorm/lijst",
        "/doc/vorm/gedeeld",
        "/doc/vorm/kring",
        "/doc/vorm/vergeten",
        "/doc/vorm/tekst",
        "/doc/paden/1"
      })
  @DisplayName("AC-3.1 to AC-3.6 a standard processor reads the same triples as from Turtle")
  void hasSameTriples(String path) {
    assertSameAsTurtle(path);
    if (!path.contains("paden")) {
      assertSameAsTurtle("/plain" + path);
    }
  }

  @Test
  @DisplayName("AC-3.2 a blank node in two places has an id")
  void identifiesSharedBlankNode() {
    JsonNode object = json(http.get("/doc/vorm/gedeeld.jsonld")).at("/@graph/0");

    assertThat(object.at("/adres/0/id").stringValue()).startsWith("_:");
    assertThat(object.at("/adres/0")).isEqualTo(object.at("/ex:postadres/0"));
    assertThat(object.at("/partner/0/adres/0/id").stringValue()).startsWith("_:");
  }

  @Test
  @DisplayName("AC-3.4 the document stays bounded, however many paths there are")
  void boundsDocument() {
    var response = http.get("/doc/paden/1.jsonld");

    assertThat(response.statusCode()).isEqualTo(200);
    // Only the length, because Surefire cannot report a failure with the document in it, and then
    // counts the test as passed
    assertThat(response.body().length()).isLessThan(2_000_000);
  }

  @Test
  @DisplayName("AC-3.6 a forgotten prefix in the data is not repaired in one format")
  void switchesPrefixOff() {
    JsonNode document = json(http.get("/doc/vorm/vergeten.jsonld"));

    assertThat(document.get("@context").toString())
        .isEqualTo("[\"" + CONTEXT + "\",{\"ex\":null}]");
    assertThat(document.at("/@graph/0/type/0").stringValue()).isEqualTo("ex:Organisatie");
    assertThat(document.at("/@graph/0").has("https://data.example.org/ns/example#andere")).isTrue();
  }

  @Test
  @DisplayName("What JSON-LD cannot express gives 406, or the next format that is accepted")
  void refusesTripleTerms() {
    var response = http.get("/doc/vorm/uitspraak.jsonld");

    assertProblem(response, 406, "not-acceptable");
    assertThat(response.body()).contains("The description cannot be expressed in JSON-LD.");
    assertThat(
            header(
                http.get("/doc/vorm/uitspraak", "Accept", "application/ld+json, text/turtle;q=0.5"),
                "Content-Type"))
        .isEqualTo("text/turtle");
  }

  @Test
  @DisplayName("AC-4.1 a context is served as it is, for scripts of other sites, and for long")
  void servesContext() throws IOException {
    var response = http.get("/context/v1.0.jsonld", "Accept", "text/html");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .isEqualTo(
            new ClassPathResource("contexts/example/v1.0.jsonld")
                .getContentAsString(StandardCharsets.UTF_8));
    assertThat(header(response, "Content-Type")).isEqualTo("application/ld+json");
    assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(header(response, "Cache-Control").split(", "))
        .containsExactlyInAnyOrder("public", "max-age=31536000", "immutable");
    assertThat(header(response, "Content-Disposition"))
        .isEqualTo("inline; filename=\"v1.0.jsonld\"");

    var head = http.send("HEAD", HOST, "/context/v1.0.jsonld");
    assertThat(head.statusCode()).isEqualTo(200);
    assertThat(header(head, "Content-Length"))
        .isEqualTo(header(response, "Content-Length"))
        .isNotNull();
    assertProblem(http.send("POST", HOST, "/context/v1.0.jsonld"), 405, "method-not-allowed");
  }

  @Test
  @DisplayName("AC-4.2, AC-4.6 all versions are served, and descriptions refer to the one in use")
  void servesEveryVersion() {
    assertThat(http.get("/older/context/v1.0.jsonld").body()).doesNotContain("naam");
    assertThat(http.get("/older/context/v1.1.jsonld").body()).contains("naam");

    JsonNode document = json(http.get("/older/doc/vorm/meer.jsonld"));
    assertThat(document.get("@context").stringValue())
        .isEqualTo("https://data.example.org/older/context/v1.0.jsonld");
    assertThat(document.at("/@graph/0").has("vb:naam")).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/context/v1.1.jsonld",
        "/context/v1.0",
        "/context/v1.0.ttl",
        "/context/v1.0.jsonld;x=1",
        "/context/v1%2E0.jsonld",
        "/context/..%2Fv1.0.jsonld",
        "/plain/context/v1.0.jsonld"
      })
  @DisplayName("AC-4.2 another version gives 404 that no cache may keep, and no query")
  void refusesUnknownContext(String path) {
    STORE.queries().clear();

    var response = http.get(path);

    assertProblem(response, 404, "not-found");
    assertThat(header(response, "Cache-Control")).isEqualTo("no-store");
    assertThat(STORE.requestCount()).isZero();
  }

  @Test
  @DisplayName("FR-4 requests for a context do not count for the limits of a client")
  void doesNotCountContexts() {
    for (int i = 0; i < 50; i++) {
      assertThat(http.get("/older/context/v1.0.jsonld").statusCode()).isEqualTo(200);
    }
  }

  @Test
  @DisplayName("AC-6.1 without a context, a document has the same structure with prefixed names")
  void writesWithoutContext() throws JSONException {
    var response = http.get("/plain/doc/bedrijf/7.jsonld");

    JSONAssert.assertEquals(
        """
        {
          "id": "https://data.example.org/id/bedrijf/7",
          "type": ["vb:Organisatie"],
          "rdfs:label": ["Zeven"],
          "http://xmlns.com/foaf/0.1/page": [
            {
              "id": "https://data.example.org/doc/bedrijf/7",
              "http://xmlns.com/foaf/0.1/primaryTopic": [
                { "id": "https://data.example.org/id/bedrijf/7" }
              ]
            }
          ]
        }
        """,
        json(response).at("/@graph/0").toString(),
        JSONCompareMode.STRICT);
    assertThat(json(response).at("/@context/id").stringValue()).isEqualTo("@id");
    assertThat(json(response).at("/@context/vb/@id").stringValue())
        .isEqualTo("https://data.example.org/ns/example#");
    assertSameAsTurtle("/plain/doc/bedrijf/7");
  }

  private void assertSameAsTurtle(String path) {
    var turtle = http.get(path + ".ttl");
    var jsonLd = http.get(path + ".jsonld");
    assertThat(turtle.statusCode()).isEqualTo(200);
    assertThat(jsonLd.statusCode()).isEqualTo(200);
    String context = json(http.get("/context/v1.0.jsonld")).get("@context").toString();
    Graph expected = graph(turtle.body(), Lang.TURTLE);

    Graph graph = graph(jsonLd.body().replace("\"" + CONTEXT + "\"", context), Lang.JSONLD);

    assertThat(expected.isEmpty()).isFalse();
    assertThat(graph.isIsomorphicWith(expected)).as(path).isTrue();
  }

  private static Graph graph(String text, Lang lang) {
    Graph graph = GraphFactory.createDefaultGraph();
    RDFParser.fromString(text, lang)
        .errorHandler(ErrorHandlerFactory.errorHandlerNoLogging)
        .parse(graph);
    return graph;
  }

  private static JsonNode json(HttpResponse<String> response) {
    return JsonMapper.shared().readTree(response.body());
  }
}
