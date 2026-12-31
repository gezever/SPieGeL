package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Stories 1 to 3 of feature 008, for the queries whose result is a graph. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.additional-location=classpath:sparql.yml",
      "spiegel.defaults.max-results=100"
    })
class SparqlGraphTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final String VB = "https://data.example.org/ns/example#";
  private static final String COMPANIES =
      "PREFIX vb: <"
          + VB
          + "> CONSTRUCT { ?s ?p ?o . ?o ?q ?v } WHERE { ?s a vb:Organisatie ; ?p ?o"
          + " OPTIONAL { ?o ?q ?v FILTER isBlank(?o) } }";

  @LocalServerPort private int port;
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
    STORE.queries().clear();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "text/turtle           | text/turtle",
        "application/n-triples | application/n-triples",
        "application/rdf+xml   | application/rdf+xml",
        "application/rdf+json  | application/rdf+json",
        "*/*                   | text/turtle",
        "text/html, application/xhtml+xml, application/xml;q=0.9, */*;q=0.8 | text/turtle"
      })
  @DisplayName("AC-1.2, AC-2.2, AC-2.3 a graph has the triples of the data source, in any format")
  void answersWithGraph(String accept, String type) {
    HttpResponse<String> answer = query(COMPANIES, "Accept", accept);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(header(answer, "Content-Type")).isEqualTo(type);
    assertThat(header(answer, "Vary")).isEqualTo("Accept");
    assertThat(header(answer, "Cache-Control")).isEqualTo("no-cache");
    Model expected = QueryExecutionFactory.create(COMPANIES, STORE.data()).execConstruct();
    assertThat(expected.size()).isGreaterThan(10);
    assertThat(read(answer).isIsomorphicWith(expected)).isTrue();
  }

  @Test
  @DisplayName("AC-1.2 a DESCRIBE has what the data source says about the resource")
  void describes() {
    String query = "DESCRIBE <https://data.example.org/id/organisatie/8>";

    Model answer = read(query(query, "Accept", "text/turtle"));

    assertThat(
            answer.isIsomorphicWith(
                QueryExecutionFactory.create(query, STORE.data()).execDescribe()))
        .isTrue();
    assertThat(answer.isEmpty()).isFalse();
  }

  @Test
  @DisplayName("AC-1.4 Turtle has the prefixes of the query, also those that it did not declare")
  void usesPrefixesOfTheQuery() {
    String answer =
        query(
                "PREFIX own: <urn:own:> CONSTRUCT { own:a rdfs:label ?l } "
                    + "{ <https://data.example.org/id/organisatie/8> rdfs:label ?l }",
                "Accept",
                "text/turtle")
            .body();

    assertThat(answer).contains("own:a").contains("rdfs:label").contains("\"Acht\"");
    assertThat(answer.lines().filter(line -> line.startsWith("PREFIX"))).hasSize(2);
  }

  @Test
  @DisplayName("AC-1.4 a relative prefix does not show where SPieGeL runs")
  void hidesWorkingDirectory() {
    for (String type : List.of("text/turtle", "application/rdf+xml", "application/ld+json")) {
      HttpResponse<String> answer =
          query(
              "PREFIX : <#> CONSTRUCT { <http://h/a> a <http://h/b> } { OPTIONAL { ?s a :c } }",
              "Accept",
              type);

      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(answer.body())
          .contains("http://h/b")
          .doesNotContain("file:", System.getProperty("user.dir"), "spiegel-relative");
    }
  }

  @Test
  @DisplayName("AC-2.7 JSON-LD has the names of the context, and an object for each subject")
  void answersInJsonLd() {
    HttpResponse<String> answer = query(COMPANIES, "Accept", "application/ld+json");

    assertThat(header(answer, "Content-Type")).isEqualTo("application/ld+json");
    Map<String, Object> document = JsonParserFactory.getJsonParser().parseMap(answer.body());
    assertThat(document).containsEntry("@context", "https://data.example.org/context/v1.0.jsonld");
    assertThat(document.get("@graph"))
        .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.list(Map.class))
        .extracting(object -> object.get("id"))
        .containsExactly(
            "https://data.example.org/id/bedrijf/42", "https://data.example.org/id/bedrijf/7");
    // The other company is a reference, and the address, which is a blank node, is in its company
    assertThat(answer.body())
        .containsOnlyOnce("\"Zeven\"")
        .containsOnlyOnce("\"1000\"")
        .contains("\"postcode\"");
    Model expected = QueryExecutionFactory.create(COMPANIES, STORE.data()).execConstruct();
    assertThat(readJsonLd(answer.body()).isIsomorphicWith(expected)).isTrue();
  }

  @Test
  @DisplayName("AC-2.7 the same in JSON, with a link to the context")
  void answersInJson() {
    for (String accept : List.of("application/json", "*/*")) {
      String format = accept.equals("*/*") ? "&_format=json" : "";
      HttpResponse<String> answer =
          http.get("/sparql?query=" + encode(COMPANIES) + format, "Accept", accept);

      assertThat(header(answer, "Content-Type")).isEqualTo("application/json");
      assertThat(answer.headers().allValues("Link"))
          .containsExactly(
              "<https://data.example.org/context/v1.0.jsonld>; "
                  + "rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"");
      assertThat(answer.body()).contains("\"@graph\"").doesNotContain("@context");
    }
    // A domain without a context has no JSON
    assertProblem(
        http.get("/_part/sparql?query=" + encode(COMPANIES), "Accept", "application/json"),
        406,
        "not-acceptable");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "CONSTRUCT { ?s a ?o } { ?s a ?o } |      | text/csv",
        "CONSTRUCT { ?s a ?o } { ?s a ?o } |      | text/html",
        "CONSTRUCT { ?s a ?o } { ?s a ?o } | csv  | */*",
        "DESCRIBE <urn:a>                  | html | */*",
        "DESCRIBE <urn:a>                  |      | application/sparql-results+json"
      })
  @DisplayName("AC-2.5, AC-2.6 a format that does not fit gives 406, without a query")
  void refusesFormats(String query, String format, String accept) {
    String parameter = format == null ? "" : "&_format=" + format;

    assertProblem(
        http.get("/sparql?query=" + encode(query) + parameter, "Accept", accept),
        406,
        "not-acceptable");
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-2.2 what RDF/XML cannot express comes in the next format, or gives 406")
  void refusesWhatIsNoXml() {
    String query = "CONSTRUCT { <urn:a> <https://example.org/ns/123> 1 } { }";

    assertProblem(query(query, "Accept", "application/rdf+xml"), 406, "not-acceptable");
    assertThat(
            header(
                query(query, "Accept", "application/rdf+xml, text/turtle;q=0.1"), "Content-Type"))
        .isEqualTo("text/turtle");
  }

  @Test
  @DisplayName("AC-3.1 a graph above the limit says that it is incomplete")
  void marksIncompleteGraphs() {
    String query = "CONSTRUCT { <urn:a> <urn:n> ?n } { VALUES ?n { 1 2 3 } }";
    HttpResponse<String> answer =
        http.get("/_part/sparql?query=" + encode(query), "Accept", "text/turtle");

    assertThat(read(answer).size()).isEqualTo(2);
    assertThat(header(answer, "Link"))
        .isEqualTo("<https://w3id.org/spiegel/ns#IncompleteResult>; rel=\"type\"");
  }

  private HttpResponse<String> query(String query, String... headers) {
    return http.exchange("GET", Http.HOST, "/sparql?query=" + encode(query), headers);
  }

  private Model readJsonLd(String document) {
    // Jena would fetch the context
    String context = http.get("/context/v1.0.jsonld", "Accept", "*/*").body();
    String inlined =
        document.replaceFirst(
            "\"@context\" ?: ?\"[^\"]*\"",
            java.util.regex.Matcher.quoteReplacement(
                context.substring(context.indexOf("\"@context\""), context.lastIndexOf('}'))));
    return RDFParser.fromString(inlined, Lang.JSONLD).toModel();
  }

  private static Model read(HttpResponse<String> answer) {
    Model model = ModelFactory.createDefaultModel();
    RDFParser.fromString(
            answer.body(), RDFLanguages.contentTypeToLang(header(answer, "Content-Type")))
        .parse(model);
    return model;
  }

  private static String encode(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
