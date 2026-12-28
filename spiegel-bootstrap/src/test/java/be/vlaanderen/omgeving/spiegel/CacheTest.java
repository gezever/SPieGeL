package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.StringReader;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.IntStream;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFLanguages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Story 2 of feature 002: get a description fast, and never an outdated one for long. Every test
 * asks for resources of its own, because the cache is shared by all.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:cache.yml")
@ExtendWith(OutputCaptureExtension.class)
class CacheTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final Executor CLIENTS = Thread::startVirtualThread;
  private static final List<String> FORMATS = List.of("ttl", "jsonld", "nt", "rdf", "rj");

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

  @AfterEach
  void repairStore() {
    STORE.setBroken(false);
    STORE.release();
    await().until(() -> STORE.runningCount() == 0);
  }

  @Test
  @DisplayName("AC-2.1 a stored description serves every format, also at the same time")
  void servesEveryFormatFromCache() {
    Model first = read(http.get("/doc/organisatie/42.ttl"), "ttl");
    assertThat(STORE.requestCount()).isEqualTo(1);

    var others =
        IntStream.range(0, 100)
            .mapToObj(i -> FORMATS.get(i % FORMATS.size()))
            .map(
                format ->
                    CompletableFuture.supplyAsync(
                        () -> read(http.get("/doc/organisatie/42." + format), format), CLIENTS))
            .toList();

    assertThat(others)
        .allSatisfy(other -> assertThat(other.join().isIsomorphicWith(first)).isTrue());
    assertThat(STORE.requestCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-2.3 a description that was stored for longer than the lifetime is fetched again")
  void fetchesAgainAfterLifetime() {
    http.get("/short/doc/organisatie/7");
    http.get("/short/doc/organisatie/7");
    assertThat(STORE.requestCount()).isEqualTo(1);

    await().pollDelay(Duration.ofMillis(1_100)).until(() -> true);

    assertThat(http.get("/short/doc/organisatie/7").statusCode()).isEqualTo(200);
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-2.4 that there is nothing about a resource is stored as well")
  void storesNotFound() {
    assertProblem(http.get("/doc/organisatie/999"), 404, "not-found");
    assertProblem(http.get("/doc/organisatie/999.nt"), 404, "not-found");

    assertThat(STORE.requestCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-2.5 a 502 is not stored")
  void retriesAfterFailure() {
    STORE.setBroken(true);
    assertProblem(http.get("/busy/failed"), 502, "source-error");

    STORE.setBroken(false);
    assertAnswered("/busy/failed");
  }

  @Test
  @DisplayName("AC-2.5 a 504 is not stored")
  void retriesAfterTimeout() {
    STORE.hold();
    assertProblem(http.get("/late/timed-out"), 504, "source-timeout");

    STORE.release();
    assertAnswered("/late/timed-out");
  }

  @Test
  @DisplayName("AC-2.5 a 503 is not stored")
  void retriesAfterOverload() {
    STORE.hold();
    var running = get("/busy/occupying");
    await().until(() -> STORE.runningCount() == 2);
    assertProblem(http.get("/busy/refused"), 503, "overloaded");

    STORE.release();
    assertThat(running.join().statusCode()).isEqualTo(200);
    assertAnswered("/busy/refused");
  }

  @Test
  @DisplayName("AC-2.6 ten requests at the same time send each query once, and share the result")
  void fetchesOnceForSimultaneousRequests() {
    var responses = tenAtOnce("/busy/shared");

    assertThat(responses).allSatisfy(r -> assertThat(r.statusCode()).isEqualTo(200));
    assertThat(responses).extracting(HttpResponse::body).containsOnly(responses.get(0).body());
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-2.6 ten requests at the same time share a failure, which is not stored")
  void sharesFailure() {
    STORE.setBroken(true);

    var responses = tenAtOnce("/busy/shared-failure");

    assertThat(responses).allSatisfy(response -> assertProblem(response, 502, "source-error"));
    assertThat(STORE.requestCount()).isEqualTo(2);

    STORE.setBroken(false);
    assertAnswered("/busy/shared-failure");
  }

  @Test
  @DisplayName(
      "AC-2.7 endpoints, domains and documents that share a resource do not share an entry")
  void keepsDescriptionsApart() {
    String full = http.get("/doc/organisatie/8.nt").body();
    String label = http.get("/label/a/8.nt").body();
    String type = http.get("/other/doc/organisatie/8.nt").body();
    String otherDocument = http.get("/label/b/8.nt").body();

    assertThat(full).contains("rdf-schema#label", "22-rdf-syntax-ns#type");
    assertThat(label).contains("rdf-schema#label", "/label/a/8>").doesNotContain("syntax-ns#type");
    assertThat(type).contains("syntax-ns#type").doesNotContain("rdf-schema#label");
    assertThat(otherDocument).contains("/label/b/8>").doesNotContain("/label/a/8>");
  }

  @Test
  @DisplayName("AC-2.9 a stored description is served while its data source is down")
  void servesWhileDataSourceIsDown() {
    http.get("/busy/stored");
    STORE.setBroken(true);

    assertAnswered("/busy/stored");
    assertProblem(http.get("/busy/not-stored"), 502, "source-error");
  }

  @Test
  @DisplayName("AC-2.12 the log entry says whether the answer came from the cache")
  void logsCache(CapturedOutput output) {
    for (String path : List.of("/label/log/42", "/label/log/998")) {
      http.get(path);
      http.get(path);

      await().until(() -> entries(output, path).size() == 2);
      assertThat(entries(output, path).get(0)).contains("\"cache_hit\":false");
      assertThat(entries(output, path).get(1)).contains("\"cache_hit\":true");
    }
  }

  private static List<String> entries(CapturedOutput output, String path) {
    return output.toString().lines().filter(line -> line.contains("GET " + path + " ")).toList();
  }

  /** Sends ten requests, and lets the data source answer once all of them are waiting. */
  private List<HttpResponse<String>> tenAtOnce(String path) {
    STORE.hold();
    var responses = IntStream.range(0, 10).mapToObj(i -> get(path)).toList();
    await().until(() -> STORE.runningCount() == 2);
    await().pollDelay(Duration.ofMillis(300)).until(() -> true);
    STORE.release();
    return responses.stream().map(CompletableFuture::join).toList();
  }

  private void assertAnswered(String path) {
    assertThat(http.get(path).statusCode()).isEqualTo(200);
  }

  private CompletableFuture<HttpResponse<String>> get(String path) {
    return CompletableFuture.supplyAsync(() -> http.get(path), CLIENTS);
  }

  private static Model read(HttpResponse<String> response, String format) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Model model = ModelFactory.createDefaultModel();
    RDFDataMgr.read(
        model,
        new StringReader(response.body()),
        null,
        RDFLanguages.filenameToLang("description." + format));
    return model;
  }
}
