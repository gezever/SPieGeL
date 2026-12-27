package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.IntStream;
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

/** Story 4 of feature 002: keep a slow data source from taking everything down. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:pool.yml")
@ExtendWith(OutputCaptureExtension.class)
class PoolTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final Executor CLIENTS = Thread::startVirtualThread;

  @LocalServerPort private int port;
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
    // A query that SPieGeL has cancelled goes on in this store
    await().until(() -> STORE.runningCount() == 0);
    STORE.queries().clear();
    STORE.takePeak();
  }

  @Test
  @DisplayName("AC-4.1 no more queries run at the same time than there are places")
  void boundsQueries() {
    var responses = IntStream.range(0, 50).mapToObj(i -> get("/ten/" + i)).toList();

    assertThat(responses).allSatisfy(r -> assertThat(r.join().statusCode()).isEqualTo(200));
    assertThat(STORE.takePeak()).isEqualTo(10);
    assertThat(STORE.requestCount()).isEqualTo(50);
  }

  @Test
  @DisplayName("AC-4.2, AC-4.3 with a full queue, or after waiting too long, the answer is 503")
  void refusesWhenOverloaded(CapturedOutput output) {
    STORE.hold();
    try {
      var running = get("/one/1");
      await().until(() -> STORE.runningCount() == 1);
      long start = System.nanoTime();
      var waiting = get("/one/2");
      await().pollDelay(Duration.ofMillis(300)).until(() -> true);

      long startOfRefused = System.nanoTime();
      assertOverloaded(http.get("/one/3"));
      assertThat(millisecondsSince(startOfRefused)).isLessThan(500);
      assertThat(waiting).isNotDone();

      assertOverloaded(waiting.join());
      assertThat(millisecondsSince(start)).isBetween(1_400L, 3_000L);
      assertThat(STORE.requestCount()).isEqualTo(1);
      assertThat(output).contains("Data source 'one' is overloaded");

      // The one that gave up has left the queue, so there is room for another
      var next = get("/one/4");
      await().pollDelay(Duration.ofMillis(300)).until(() -> true);
      STORE.release();
      assertThat(running.join().statusCode()).isEqualTo(200);
      assertThat(next.join().statusCode()).isEqualTo(200);
    } finally {
      STORE.release();
    }
  }

  @Test
  @DisplayName("AC-4.4 a stuck data source holds up nothing that does not need it")
  void answersWhatDoesNotNeedStuckDataSource() {
    String tag = header(http.get("/stuck/stored"), "ETag");
    STORE.hold();
    try {
      var running = get("/stuck/1");
      await().until(() -> STORE.runningCount() == 1);
      var waiting = get("/stuck/2");
      await().pollDelay(Duration.ofMillis(300)).until(() -> true);
      assertProblem(http.get("/stuck/3"), 503, "overloaded");

      long start = System.nanoTime();
      assertThat(http.get("/other/42").statusCode()).isEqualTo(200);
      assertThat(http.get("/stuck/stored").statusCode()).isEqualTo(200);
      assertThat(http.get("/stuck/stored", "If-None-Match", tag).statusCode()).isEqualTo(304);
      assertThat(http.get("/id/1").statusCode()).isEqualTo(303);
      assertThat(millisecondsSince(start)).isLessThan(1_000);

      assertThat(running).isNotDone();
      assertThat(waiting).isNotDone();
      STORE.release();
      assertThat(running.join().statusCode()).isEqualTo(200);
      assertThat(waiting.join().statusCode()).isEqualTo(200);
    } finally {
      STORE.release();
    }
  }

  @Test
  @DisplayName("AC-4.5 the queries of a description run at the same time")
  void runsQueriesTogether() {
    long start = System.nanoTime();

    assertThat(http.get("/together/1").statusCode()).isEqualTo(200);

    assertThat(millisecondsSince(start)).isLessThan(550);
    assertThat(STORE.takePeak()).isEqualTo(3);
  }

  @Test
  @DisplayName("AC-4.6 a description with more queries than places is answered")
  void takesTurns() {
    assertThat(http.get("/many/1").statusCode()).isEqualTo(200);

    assertThat(STORE.requestCount()).isEqualTo(5);
    assertThat(STORE.takePeak()).isEqualTo(2);
  }

  @ParameterizedTest
  @CsvSource({
    "/failing/1, 502, source-error, /many/2",
    "/late/1, 504, source-timeout, /after-late/1"
  })
  @DisplayName("AC-4.7 when one query fails, the others are cancelled and give their places back")
  void cancelsOtherQueries(String path, int status, String type, String next) {
    long start = System.nanoTime();

    assertProblem(http.get(path), status, type);

    // Without a queue, there is only an answer once a place is free
    await().atMost(Duration.ofSeconds(1)).until(() -> http.get(next).statusCode() == 200);
    assertThat(millisecondsSince(start)).isLessThan(2_000);
  }

  private CompletableFuture<HttpResponse<String>> get(String path) {
    return CompletableFuture.supplyAsync(() -> http.get(path), CLIENTS);
  }

  private static void assertOverloaded(HttpResponse<String> response) {
    assertProblem(response, 503, "overloaded");
    assertThat(header(response, "Retry-After")).isEqualTo("2");
    assertThat(header(response, "Cache-Control")).isEqualTo("no-store");
  }

  private static long millisecondsSince(long start) {
    return Duration.ofNanos(System.nanoTime() - start).toMillis();
  }
}
