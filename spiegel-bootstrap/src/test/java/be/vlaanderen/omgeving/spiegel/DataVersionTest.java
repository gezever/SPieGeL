package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 2 of feature 002, for domains with a data version. Every test sets versions of its own. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:versions.yml")
@ExtendWith(OutputCaptureExtension.class)
class DataVersionTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final Executor CLIENTS = Thread::startVirtualThread;

  /** Longer than the interval, and than the lifetime of a domain without a version. */
  private static final Duration LONGER = Duration.ofMillis(1_500);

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
    STORE.release();
    await().until(() -> STORE.runningCount() == 0);
  }

  @Test
  @DisplayName("AC-2.2 new data shows after the interval, and until then nothing is fetched again")
  void followsVersion(CapturedOutput output) {
    publish("a1", output);
    assertThat(http.get("/wide/doc/x/1").body()).contains("\"a1\"");
    pause(LONGER);
    assertThat(http.get("/wide/doc/x/1").body()).contains("\"a1\"");
    assertThat(STORE.requestCount()).isEqualTo(1);

    STORE.setVersion("a2");
    pause(LONGER);

    assertThat(http.get("/wide/doc/x/1").body()).contains("\"a2\"");
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-2.4 what did not exist is looked up again under a new version, and only then")
  void looksUpAgainUnderNewVersion(CapturedOutput output) {
    publish("b1", output);
    assertProblem(http.get("/wide/doc/x/only-in-b2"), 404, "not-found");
    pause(LONGER);
    assertProblem(http.get("/wide/doc/x/only-in-b2"), 404, "not-found");
    assertThat(STORE.requestCount()).isEqualTo(1);

    publish("b2", output);

    assertThat(http.get("/wide/doc/x/only-in-b2").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-2.8 a description fetched under the old version is not used under the new one")
  void doesNotMixVersions(CapturedOutput output) {
    publish("c1", output);
    STORE.hold();
    var old = get("/wide/doc/x/2");
    await().until(() -> STORE.runningCount() == 1);

    publish("c2", output);
    var current = get("/wide/doc/x/2");
    await().until(() -> STORE.runningCount() == 2);
    STORE.release();

    assertThat(old.join().body()).contains("\"c1\"");
    assertThat(current.join().body()).contains("\"c2\"");
    assertThat(http.get("/wide/doc/x/2").body()).contains("\"c2\"");
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-4.8 a full queue does not hold up the reading of the version")
  void readsVersionPastQueue(CapturedOutput output) {
    STORE.hold();
    var running = get("/narrow/doc/x/1");
    await().until(() -> STORE.runningCount() == 1);
    assertProblem(http.get("/narrow/doc/x/2"), 503, "overloaded");

    STORE.setVersion("d1");

    await().until(() -> output.toString().contains("Tenant 'narrow' has data version 'd1'"));
    assertThat(running).isNotDone();
    STORE.release();
    assertThat(running.join().statusCode()).isEqualTo(200);
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      textBlock =
          """
          e1, 200, {"head":{"vars":["v"]}#"results":{"bindings":[]}},                 no row
          e2, 200, {"head":{"vars":["v"]}#"results":{"bindings":[{"v":{"type":"literal"#"value":"1"}}#{"v":{"type":"literal"#"value":"2"}}]}}, more than one row
          e3, 500, secret-of-the-store,                                               HTTP status 500
          """)
  @DisplayName(
      "AC-6.4 the last version stays in use while it cannot be read, and the log says once")
  void keepsLastVersion(
      String version, int status, String body, String reason, CapturedOutput output) {
    publish(version, output);
    http.get("/wide/doc/x/3");
    int queries = STORE.requestCount();

    STORE.setVersionAnswer(status, "application/sparql-results+json", body.replace('#', ','));
    int readings = STORE.versionCount();
    await().until(() -> STORE.versionCount() >= readings + 6); // three for each tenant

    assertThat(http.get("/wide/doc/x/3").body()).contains("\"" + version + "\"");
    assertThat(STORE.requestCount()).isEqualTo(queries);
    assertThat(output.toString().lines().filter(line -> line.contains("cannot be read")))
        .filteredOn(line -> line.contains("tenant 'wide'"))
        .singleElement()
        .asString()
        .contains("the last known one is in use", reason, "WARN");
    assertThat(output).doesNotContain("the version }", StubSparqlEndpoint.SECRET);

    STORE.setVersion(version);
    await()
        .until(
            () ->
                output.toString().contains("The data version of tenant 'wide' can be read again"));
    assertThat(http.get("/wide/doc/x/3").statusCode()).isEqualTo(200);
    assertThat(STORE.requestCount()).isEqualTo(queries);
  }

  /** Sets a version, and waits until SPieGeL has read it. */
  private static void publish(String version, CapturedOutput output) {
    STORE.setVersion(version);
    await()
        .until(
            () -> output.toString().contains("Tenant 'wide' has data version '" + version + "'"));
  }

  private static void pause(Duration duration) {
    await().pollDelay(duration).until(() -> true);
  }

  private CompletableFuture<HttpResponse<String>> get(String path) {
    return CompletableFuture.supplyAsync(() -> http.get(path), CLIENTS);
  }
}
