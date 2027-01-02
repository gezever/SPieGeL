package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.StringReader;
import java.net.http.HttpResponse;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 3 of feature 002: know that a description is not complete. The ceiling is 100 triples. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:ceiling.yml")
@ExtendWith(OutputCaptureExtension.class)
class CeilingTest {

  private static final String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteDescription";
  private static final String MARK = "<" + INCOMPLETE + ">; rel=\"type\"";

  /** The links between the resource and its document. */
  private static final int LINKS = 2;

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
    STORE.queries().clear();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ttl", "jsonld", "nt", "rdf", "rj"})
  @DisplayName("AC-3.1, AC-3.2 above the ceiling, a description is cut off and says so")
  void marksIncompleteDescription(String format) {
    assertIncomplete(http.get("/nt/1000." + format), "/nt/1000", format);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/nt/100", "/ttl/100", "/rdf/100", "/nt/99"})
  @DisplayName("AC-3.3 a description with exactly as many triples as the ceiling is complete")
  void acceptsAsManyAsCeiling(String path) {
    assertComplete(http.get(path + ".nt"), Integer.parseInt(path.replaceAll(".*/", "")));
  }

  @Test
  @DisplayName("AC-3.4 a triple that two queries return counts once")
  void countsDistinctTriples() {
    assertComplete(http.get("/overlapping/1.nt"), 100);
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-3.4 the ceiling holds for all queries together, and none is sent after it")
  void countsQueriesTogether() {
    assertIncomplete(http.get("/together/1.nt"), "/together/1", "nt");
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @RepeatedTest(20)
  @DisplayName("AC-3.4 the ceiling also holds for queries that run at the same time")
  void countsParallelQueriesTogether(RepetitionInfo repetition) {
    String document = "/parallel/" + repetition.getCurrentRepetition(); // not from the cache

    assertIncomplete(http.get(document + ".nt"), document, "nt");
  }

  @ParameterizedTest
  @ValueSource(strings = {"nt", "ttl", "rdf"})
  @Timeout(8) // less than the time-out of the data source
  @DisplayName("AC-3.5 an answer without end is read up to the ceiling, and the connection closed")
  void stopsReading(String answer) {
    int before = STORE.cutOffCount();

    assertIncomplete(http.get("/" + answer + "/0.nt"), "/" + answer + "/0", "nt");

    await().until(() -> STORE.cutOffCount() > before);
  }

  @Test
  @DisplayName("AC-3.6 an incomplete description is stored, and HEAD and 304 say so as well")
  void marksStoredDescription() {
    var first = http.get("/nt/2000.nt");
    int queries = STORE.requestCount();
    String tag = Http.header(first, "ETag");

    assertIncomplete(http.get("/nt/2000.nt"), "/nt/2000", "nt");
    var head = http.send("HEAD", Http.HOST, "/nt/2000.nt");
    var notModified = http.get("/nt/2000.nt", "If-None-Match", tag);

    assertThat(head.headers().allValues("Link")).contains(MARK);
    assertThat(notModified.statusCode()).isEqualTo(304);
    assertThat(notModified.headers().allValues("Link")).contains(MARK);
    assertThat(STORE.requestCount()).isEqualTo(queries);
  }

  @Test
  @DisplayName("AC-3.7 the log entry names the endpoint, and says that the ceiling was reached")
  void logsCeiling(CapturedOutput output) {
    http.get("/nt/100");
    http.get("/nt/101");

    // The entry follows after the response
    await().until(() -> output.toString().contains("GET /nt/101 200"));
    // An entry of the test before this one can still come in
    assertThat(
            output
                .toString()
                .lines()
                .filter(line -> line.contains("GET /nt/100 ") || line.contains("GET /nt/101 "))
                .filter(line -> line.contains("ceiling_reached")))
        .singleElement()
        .asString()
        .contains("GET /nt/101 200", "\"endpoint\":\"example.nt\"", "\"ceiling_reached\":true");
  }

  private static void assertIncomplete(
      HttpResponse<String> response, String document, String format) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Model description = read(response, format);
    assertThat(description.size()).isEqualTo(100 + LINKS + 1);
    assertThat(
            description.contains(
                ResourceFactory.createResource("https://data.example.org" + document),
                RDF.type,
                ResourceFactory.createResource(INCOMPLETE)))
        .isTrue();
    assertThat(response.headers().allValues("Link")).hasSize(7).contains(MARK);
  }

  private static void assertComplete(HttpResponse<String> response, int triples) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(read(response, "nt").size()).isEqualTo(triples + LINKS);
    assertThat(response.body()).doesNotContain(INCOMPLETE);
    assertThat(response.headers().allValues("Link")).hasSize(6).doesNotContain(MARK);
  }

  private static Model read(HttpResponse<String> response, String format) {
    Model model = ModelFactory.createDefaultModel();
    RDFDataMgr.read(
        model,
        new StringReader(response.body()),
        null,
        RDFLanguages.filenameToLang("description." + format));
    return model;
  }
}
