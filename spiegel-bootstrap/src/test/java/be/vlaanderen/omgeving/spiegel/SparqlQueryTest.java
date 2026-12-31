package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Stories 1 to 4 of feature 008: query a domain, for tables and truth values. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:sparql.yml")
class SparqlQueryTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final String FORM = "application/x-www-form-urlencoded";
  private static final String QUERY = "application/sparql-query";
  private static final String JSON = "application/sparql-results+json";
  private static final String XML = "application/sparql-results+xml";
  private static final String INCOMPLETE =
      "<https://w3id.org/spiegel/ns#IncompleteResult>; rel=\"type\"";
  private static final String LABEL =
      "SELECT ?l { <https://data.example.org/id/organisatie/42> rdfs:label ?l } ORDER BY ?l";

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
    STORE.forms().clear();
  }

  @Test
  @DisplayName("AC-1.1, AC-1.2 the three ways to send a query give the same answer")
  void answersInThreeWays() {
    String expected =
        """
        {"head":{"vars":["l"]},"results":{"bindings":[\
        {"l":{"type":"literal","value":"Example","xml:lang":"en"}},\
        {"l":{"type":"literal","value":"Voorbeeld","xml:lang":"nl"}}]}}""";
    List<HttpResponse<String>> answers =
        List.of(
            query(LABEL),
            http.post("/sparql", FORM, "query=" + encode(LABEL)),
            http.post("/sparql", FORM + "; charset=UTF-8", "a=b&query=" + encode(LABEL)),
            http.post("/sparql", QUERY, LABEL),
            http.post("/sparql", QUERY + ";charset=utf-8", LABEL));

    assertThat(answers)
        .allSatisfy(
            answer -> {
              assertThat(answer.statusCode()).isEqualTo(200);
              assertThat(answer.body()).isEqualTo(expected);
              assertThat(header(answer, "Content-Type")).isEqualTo(JSON);
              assertThat(header(answer, "Vary")).isEqualTo("Accept");
              assertThat(header(answer, "Cache-Control")).isEqualTo("no-cache");
              assertThat(header(answer, "Access-Control-Allow-Origin")).isEqualTo("*");
              assertThat(header(answer, "ETag")).isNull();
              assertThat(header(answer, "Link")).isNull();
            });
    HttpResponse<String> head = http.exchange("HEAD", Http.HOST, "/sparql?query=" + encode(LABEL));
    assertThat(head.statusCode()).isEqualTo(200);
    assertThat(head.body()).isEmpty();
    assertThat(header(head, "Content-Type")).isEqualTo(JSON);
  }

  @ParameterizedTest
  @ValueSource(strings = {"GET", "POST"})
  @DisplayName(
      "AC-1.6 a script of another site may send a query and read the answer and the errors")
  void opensToScripts(String method) {
    HttpResponse<String> preflight =
        http.exchange(
            "OPTIONS",
            Http.HOST,
            "/sparql",
            "Origin",
            "https://site.example",
            "Access-Control-Request-Method",
            method,
            "Access-Control-Request-Headers",
            "content-type");

    assertThat(preflight.statusCode()).isEqualTo(204);
    assertThat(header(preflight, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(header(preflight, "Access-Control-Allow-Methods").split(", ")).contains(method);
    assertThat(header(preflight, "Access-Control-Allow-Headers")).isEqualTo("*");
    for (String query : List.of(LABEL, "nonsense")) {
      HttpResponse<String> answer =
          http.post("/sparql", QUERY, query, "Origin", "https://site.example");
      assertThat(header(answer, "Access-Control-Allow-Origin")).isEqualTo("*");
      assertThat(header(answer, "Access-Control-Expose-Headers").split(", "))
          .contains("Link", "Retry-After");
    }
  }

  @Test
  @DisplayName("AC-1.2 characters outside ASCII arrive as they are, in every way")
  void keepsCharacters() {
    String query = "SELECT (\"é\ud83d\ude00+&%\" AS ?x) {}";

    for (var answer :
        List.of(
            query(query),
            http.post("/sparql", FORM, "query=" + encode(query)),
            http.post("/sparql", QUERY, query))) {
      assertThat(answer.body()).contains("\"value\":\"é\ud83d\ude00+&%\"");
    }
    assertThat(STORE.queries()).hasSize(3).containsOnly(query);
  }

  @Test
  @DisplayName("AC-1.3 the graphs of the protocol go to the data source, from the URL or the form")
  void passesGraphsOn() {
    String graphs = "default-graph-uri=urn%3Aa&default-graph-uri=urn%3Ab&named-graph-uri=urn%3Ac";

    http.get("/sparql?query=" + encode("ASK { }") + "&" + graphs + "&timeout=1", "Accept", "*/*");
    http.post("/sparql", FORM, "timeout=1&query=" + encode("ASK { }") + "&" + graphs);
    http.post("/sparql?timeout=1&" + graphs, QUERY, "ASK { }");

    // Also FR-1: a parameter of the store's own does not
    assertThat(STORE.forms()).hasSize(3).containsOnly("query=" + encode("ASK { }") + "&" + graphs);
  }

  @Test
  @DisplayName("AC-1.4, AC-1.5 declarations that are missing are added, and nothing else")
  void addsDeclarations() {
    query(LABEL);
    query("PREFIX rdfs: <urn:own:> SELECT * { ?s rdfs:label ?o }");

    assertThat(STORE.queries())
        .containsExactly(
            "PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> " + LABEL,
            "PREFIX rdfs: <urn:own:> SELECT * { ?s rdfs:label ?o }");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "application/sparql-results+json | application/sparql-results+json",
        "application/sparql-results+xml  | application/sparql-results+xml",
        "text/csv                        | text/csv;charset=UTF-8",
        "text/tab-separated-values       | text/tab-separated-values;charset=UTF-8",
        "application/json                | application/sparql-results+json",
        "*/*                             | application/sparql-results+json",
        "text/*                          | text/csv;charset=UTF-8",
        "text/html, */*;q=0.8            | application/sparql-results+json",
        "text/html, application/xhtml+xml, application/xml;q=0.9, */*;q=0.8"
            + " | application/sparql-results+json",
        "text/csv;q=0.5, application/sparql-results+xml | application/sparql-results+xml",
        "text/turtle, text/csv;q=0.1     | text/csv;charset=UTF-8",
        // What the client excludes, it does not get by another name
        "application/sparql-results+json;q=0, */*                | application/sparql-results+xml",
        "application/sparql-results+json;q=0, application/*      | application/sparql-results+xml",
        "application/sparql-results+json;q=0, application/json, text/csv | text/csv;charset=UTF-8",
        "application/sparql-results+json;q=0.5, */*              | application/sparql-results+xml",
        "*/*;q=0, application/json       | application/sparql-results+json",
        "application/json;q=0, */*       | application/sparql-results+json"
      })
  @DisplayName("AC-2.1, AC-2.3, AC-2.4 the client chooses the format")
  void negotiates(String accept, String type) {
    HttpResponse<String> answer = query(LABEL, "Accept", accept);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(header(answer, "Content-Type")).isEqualTo(type);
    assertThat(answer.body()).contains("Voorbeeld");
  }

  @ParameterizedTest
  @CsvSource({
    "json, application/sparql-results+json",
    "xml, application/sparql-results+xml",
    "csv, text/csv;charset=UTF-8",
    "tsv, text/tab-separated-values;charset=UTF-8"
  })
  @DisplayName("AC-2.5 _format wins from Accept, in the URL and in a form")
  void takesParameter(String format, String type) {
    HttpResponse<String> answer =
        http.get("/sparql?_format=" + format + "&query=" + encode(LABEL), "Accept", "text/turtle");

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(header(answer, "Content-Type")).isEqualTo(type);
    assertThat(header(answer, "Vary")).isNull();
    assertThat(header(answer, "Content-Disposition"))
        .isEqualTo("inline; filename=\"sparql." + format + "\"");
    assertThat(
            header(
                http.post("/sparql", FORM, "_format=" + format + "&query=" + encode(LABEL)),
                "Content-Type"))
        .isEqualTo(type);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "SELECT * { } |          | text/turtle",
        "SELECT * { } |          | text/html",
        "SELECT * { } | ttl      | */*",
        "SELECT * { } | html     | */*",
        "ASK { }      |          | application/sparql-results+json;q=0, application/json",
        "ASK { }      |          | text/csv",
        "ASK { }      | csv      | */*"
      })
  @DisplayName("AC-2.1, AC-2.5, AC-2.6 a format that does not fit gives 406, without a query")
  void refusesFormats(String query, String format, String accept) {
    String parameter = format == null ? "" : "&_format=" + format;
    HttpResponse<String> answer =
        http.get("/sparql?query=" + encode(query) + parameter, "Accept", accept);

    assertProblem(answer, 406, "not-acceptable");
    assertThat(header(answer, "Vary")).isEqualTo(format == null ? "Accept" : null);
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-2.8 what XML cannot express comes in the next format, or gives 406")
  void refusesWhatIsNoXml() {
    String control = "SELECT (\"a\\u0001b\" AS ?x) {}";

    assertProblem(query(control, "Accept", XML), 406, "not-acceptable");
    HttpResponse<String> next = query(control, "Accept", XML + ", " + JSON + ";q=0.5");
    assertThat(header(next, "Content-Type")).isEqualTo(JSON);
  }

  @Test
  @DisplayName("AC-3.1, AC-3.2 above the limit, the answer says that it is incomplete")
  void marksIncompleteResults() {
    String five = "SELECT ?n { VALUES ?n { 1 2 3 4 5 } }";
    String six = "SELECT ?n { VALUES ?n { 1 2 3 4 5 6 } }";

    assertThat(header(query(five), "Link")).isNull();
    assertThat(query(five).body()).doesNotContain("IncompleteResult");
    for (String type : List.of(JSON, XML, "text/csv", "text/tab-separated-values")) {
      HttpResponse<String> answer = query(six, "Accept", type);
      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(header(answer, "Link")).isEqualTo(INCOMPLETE);
      assertThat(answer.body()).contains("5").doesNotContain(">6<", "\"6\"", "\n6");
      assertThat(answer.body().contains("IncompleteResult")).isEqualTo(!type.startsWith("text/"));
    }
    HttpResponse<String> other = http.get("/_part/sparql?query=" + encode(five), "Accept", "*/*");
    assertThat(header(other, "Link")).isEqualTo(INCOMPLETE);
  }

  @ParameterizedTest
  @CsvSource({"206, 502, source-error", "500, 502, source-error", "400, 400, invalid-query"})
  @DisplayName("AC-3.5, AC-4.3 what the data source says when it does not answer")
  void tellsFailures(int status, int expected, String type) {
    STORE.setScript(status, JSON, "{\"head\":{},\"boolean\":true, \"" + StubSparqlEndpoint.SECRET);

    HttpResponse<String> answer = scripted("ASK { }");

    assertProblem(answer, expected, type);
    assertThat(answer.body()).doesNotContain(StubSparqlEndpoint.SECRET, "scripted", "ASK");
    assertThat(header(answer, "Cache-Control")).isEqualTo(expected == 502 ? "no-store" : null);
  }

  @Test
  @DisplayName("AC-3.4 an answer that breaks off is never a part with status 200")
  void refusesParts() {
    STORE.setScript(
        200,
        JSON,
        "{\"head\":{\"vars\":[\"n\"]},\"results\":{\"bindings\":["
            + "{\"n\":{\"type\":\"literal\",\"value\":\"1\"}},");
    assertProblem(scripted("SELECT ?n { }"), 502, "source-error");
  }

  @Test
  @DisplayName("AC-4.4 a data source that is too slow gives 504")
  void refusesSlowness() {
    STORE.setScript(
        exchange -> {
          try {
            Thread.sleep(2_000);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    assertProblem(scripted("ASK { }"), 504, "source-timeout");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "SELECT * { ?s ?p }                     | The query is not valid SPARQL 1.1.  | 18",
        "SELECT * { ?s foaf:name 'secret' }     | The query uses a prefix that it does not declare. | 15",
        "ASK { SERVICE <http://secret/> { } }   | SERVICE is not allowed.             | 7",
        "INSERT DATA { <a:a> <a:b> <a:secret> } | Only queries are allowed, and no updates. | ",
        "''                                     | The query is not valid SPARQL 1.1.  | "
      })
  @DisplayName("AC-4.1, AC-4.2, AC-4.5, AC-5.1 an invalid query is told what is wrong, and where")
  void refusesInvalidQueries(String query, String detail, Integer column) {
    HttpResponse<String> answer = query(query, "Accept", Http.BROWSER);

    assertProblem(answer, 400, "invalid-query");
    Map<String, Object> problem = JsonParserFactory.getJsonParser().parseMap(answer.body());
    assertThat(problem).containsEntry("detail", detail);
    if (column == null) {
      assertThat(problem).doesNotContainKeys("line", "column");
    } else {
      assertThat(problem).containsEntry("line", 1).containsEntry("column", column);
    }
    assertThat(answer.body()).doesNotContain("secret", "?s", "foaf");
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-4.2 an update is told that only queries are allowed, however it is sent")
  void refusesUpdates() {
    for (var answer :
        List.of(
            http.post("/sparql", FORM, "update=" + encode("CLEAR ALL")),
            http.post("/sparql", "application/sparql-update", "CLEAR ALL"),
            http.post("/sparql", QUERY, "CLEAR ALL"),
            http.get("/sparql?update=" + encode("CLEAR ALL"), "Accept", "*/*"))) {
      assertProblem(answer, 400, "invalid-query");
      assertThat(answer.body()).contains("Only queries are allowed");
    }
  }

  @Test
  @DisplayName("AC-4.6 what does not follow the protocol is refused")
  void refusesOtherRequests() {
    String ask = "query=" + encode("ASK { }");
    assertProblem(http.get("/sparql?" + ask + "&" + ask), 400, "invalid-request");
    assertProblem(http.post("/sparql?" + ask, FORM, ask), 400, "invalid-request");
    assertProblem(http.post("/sparql?" + ask, QUERY, "ASK { }"), 400, "invalid-request");
    assertProblem(http.post("/sparql", FORM, "a=b"), 400, "invalid-request");
    assertProblem(http.post("/sparql", FORM, "query=%zz"), 400, "invalid-request");
    assertProblem(http.get("/sparql?" + ask, "Accept", "nonsense"), 400, "invalid-request");
    for (String type : new String[] {"text/plain", "application/json", "nonsense", null}) {
      assertProblem(http.post("/sparql", type, "ASK { }"), 415, "unsupported-media-type");
    }
    for (String method : List.of("PUT", "DELETE", "PATCH", "OPTIONS")) {
      HttpResponse<String> answer = http.exchange(method, Http.HOST, "/sparql?" + ask);
      assertProblem(answer, 405, "method-not-allowed");
      assertThat(header(answer, "Allow")).isEqualTo("GET, HEAD, POST");
    }
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-5.3 a query that is too long is refused, however long")
  void refusesLongQueries() {
    for (int length : new int[] {100_001, 1_500_000, 2_200_000}) {
      String query = "ASK { } #" + "x".repeat(length - 9);
      assertProblem(http.post("/sparql", QUERY, query), 400, "invalid-query");
      assertProblem(http.post("/sparql", FORM, "query=" + encode(query)), 400, "invalid-query");
    }
    try {
      http.post("/sparql", QUERY, "x".repeat(5_000_000));
    } catch (UncheckedIOException e) {
      // Tomcat does not read a body to its end when it is this long, and closes the connection
    }
    String deep = "ASK " + "{".repeat(40_000) + "}".repeat(40_000);
    assertProblem(http.post("/sparql", QUERY, deep), 400, "invalid-query");
    assertThat(STORE.queries()).isEmpty();
    // The longest that is allowed
    String longest = "ASK { } #" + "é".repeat(99_991);
    assertThat(http.post("/sparql", QUERY, longest).statusCode()).isEqualTo(200);
    assertThat(http.post("/sparql", FORM, "query=" + encode(longest)).statusCode()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/sparql?query=x", "/sparql?query=%zz", "/scripted/query?query=x"})
  @DisplayName("AC-4.5 an error is JSON for a browser too, also one that Tomcat finds")
  void answersBrowsersInJson(String path) throws Exception {
    String answer = http.rawRequest("GET " + path + " HTTP/1.1", "Accept: " + Http.BROWSER);

    assertThat(answer).startsWith("HTTP/1.1 400").contains("application/problem+json");
    assertThat(answer).doesNotContain("text/html", "Vary: Accept");
  }

  @Test
  @DisplayName("AC-6.1 to AC-6.3 only the paths of configured endpoints answer")
  void answersOnConfiguredPaths() {
    String ask = "?query=" + encode("ASK { }");
    STORE.setScript(200, JSON, "{\"head\":{},\"boolean\":false}");

    assertThat(http.get("/sparql" + ask, "Accept", "*/*").body()).contains("true");
    assertThat(http.get("/scripted/query" + ask, "Accept", "*/*").body()).contains("false");
    assertProblem(http.send("GET", "without.example", "/sparql" + ask), 404, "not-found");
    assertProblem(http.get("/sparql.json" + ask), 404, "not-found");
    assertProblem(http.get("/sparql/" + ask), 404, "not-found");
    assertProblem(http.get("/_part/id/a/1"), 404, "not-found");
    // Descriptions go on as before
    assertThat(http.get("/doc/organisatie/42").statusCode()).isEqualTo(200);
  }

  private HttpResponse<String> query(String query, String... headers) {
    return http.exchange("GET", Http.HOST, "/sparql?query=" + encode(query), headers);
  }

  private HttpResponse<String> scripted(String query) {
    return http.exchange("GET", Http.HOST, "/scripted/query?query=" + encode(query));
  }

  private static String encode(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
