package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Story 5 of feature 008: queries of callers harm nobody. The data source keeps every query with
 * the comment {@code # hold} until the end of the test.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:sparql-limits.yml")
@ExtendWith(OutputCaptureExtension.class)
class SparqlLimitsTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final String HOLD = "ASK { } # hold";
  private static final String ASK = "ASK { }";
  private static final String TRUE = "{\"head\":{},\"boolean\":true}";
  private static final String TRIPLE = "<https://data.example.org/id/1> <urn:p> <urn:o> .";

  /** 10,000 rows of about 1 kB: the highest number of results, in about 10 MB. */
  private static final String MANY =
      IntStream.range(0, 10_000)
          .mapToObj(i -> "{\"x\":{\"type\":\"literal\",\"value\":\"" + "x".repeat(1_000) + "\"}}")
          .collect(
              Collectors.joining(
                  ",", "{\"head\":{\"vars\":[\"x\"]},\"results\":{\"bindings\":[", "]}}"));

  @LocalServerPort private int port;

  @Autowired
  @Qualifier("largeResponses")
  private Object largeResponses;

  private final CountDownLatch gate = new CountDownLatch(1);
  private final AtomicInteger held = new AtomicInteger();
  private final List<CompletableFuture<HttpResponse<String>>> waiting = new ArrayList<>();
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
    STORE.setScript(this::answer);
  }

  @AfterEach
  void release() {
    gate.countDown();
    waiting.forEach(CompletableFuture::join);
  }

  private void answer(HttpExchange exchange) throws IOException {
    String query =
        URLDecoder.decode(
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
            StandardCharsets.UTF_8);
    if (query.contains("# hold")) {
      held.incrementAndGet();
      try {
        gate.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    boolean graph = query.contains("CONSTRUCT");
    byte[] body =
        (graph ? TRIPLE : query.contains("SELECT") ? MANY : TRUE).getBytes(StandardCharsets.UTF_8);
    exchange
        .getResponseHeaders()
        .add("Content-Type", graph ? "application/n-triples" : "application/sparql-results+json");
    exchange.sendResponseHeaders(200, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }

  @Test
  @DisplayName("AC-5.4, AC-5.5 when all places are taken, queries get 503 and descriptions go on")
  void leavesDescriptionsAlone() {
    start("192.0.2.1");
    start("192.0.2.2");
    start("192.0.2.3");
    await().until(() -> held.get() == 3);
    start("192.0.2.4"); // in the queue

    await()
        .atMost(Duration.ofMillis(1_200))
        .untilAsserted(
            () -> {
              HttpResponse<String> refused = query("192.0.2.5", ASK);
              assertProblem(refused, 503, "overloaded");
              assertThat(header(refused, "Retry-After")).isNotNull();
              assertThat(header(refused, "Cache-Control")).isEqualTo("no-store");
            });
    for (int i = 0; i < 20; i++) {
      assertThat(http.get("/doc/" + i).statusCode()).isEqualTo(200);
    }
    assertThat(held.get()).isEqualTo(3);
  }

  @Test
  @DisplayName("AC-5.6 a client with two queries running gets 429 for the third, others do not")
  void limitsRunningQueries() {
    start("192.0.2.11");
    start("192.0.2.11");
    await().until(() -> held.get() == 2);

    for (int i = 0; i < 5; i++) {
      HttpResponse<String> refused = query("192.0.2.11", ASK);
      assertProblem(refused, 429, "rate-limited");
      assertThat(header(refused, "Retry-After")).isEqualTo("1");
    }
    assertThat(query("192.0.2.12", ASK).statusCode()).isEqualTo(200);
    assertThat(http.get("/doc/1", "X-Forwarded-For", "192.0.2.11").statusCode()).isEqualTo(200);

    release();
    assertThat(query("192.0.2.11", ASK).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-5.7 the limit per minute is that of queries only, and counts invalid ones")
  void limitsQueriesPerMinute() {
    String client = "192.0.2.21";
    String path = "/slow/sparql?query=";
    assertThat(from(client, path + encode(ASK)).statusCode()).isEqualTo(200);
    assertThat(from(client, path + "nonsense").statusCode()).isEqualTo(400);

    HttpResponse<String> refused = from(client, path + encode(ASK));

    assertProblem(refused, 429, "rate-limited");
    assertThat(header(refused, "Retry-After")).isIn("59", "60");
    assertThat(from(client, "/slow/doc/1").statusCode()).isEqualTo(200);
    assertThat(from(client, "/sparql?query=" + encode(ASK)).statusCode()).isEqualTo(200);
    assertThat(from("192.0.2.22", path + encode(ASK)).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-5.8 the places of a client that has gone are free when the time-out ends")
  void freesPlaces() throws IOException {
    String client = "192.0.2.31";
    for (int i = 0; i < 2; i++) {
      try (Socket socket = new Socket("localhost", port)) {
        send(socket, client, HOLD);
        int now = i + 1;
        await().until(() -> held.get() == now);
      }
    }
    // The time-out is two seconds
    await().atMost(Duration.ofSeconds(3)).until(() -> query(client, ASK).statusCode() == 200);
  }

  @Test
  @DisplayName("AC-5.9 results for slow clients take no more memory than large responses may")
  void boundsMemory() throws IOException {
    int size = query("192.0.2.40", "SELECT * { }").body().length();
    assertThat(size).isGreaterThan(10_000_000);
    Object before = ReflectionTestUtils.getField(largeResponses, "room");
    ReflectionTestUtils.setField(largeResponses, "room", 3L * size + size / 2);
    List<Socket> clients = new ArrayList<>();
    try {
      List<String> statuses = new ArrayList<>();
      for (int i = 0; i < 10; i++) {
        Socket slow = new Socket();
        clients.add(slow);
        slow.setReceiveBufferSize(4_096);
        slow.connect(new InetSocketAddress("localhost", port));
        send(slow, "192.0.2." + (41 + i), "SELECT * { }");
        statuses.add(new String(slow.getInputStream().readNBytes(12), StandardCharsets.US_ASCII));
      }
      assertThat(statuses.subList(0, 3)).containsOnly("HTTP/1.1 200");
      assertThat(statuses.subList(3, 10)).containsOnly("HTTP/1.1 503");
    } finally {
      for (Socket client : clients) {
        client.close();
      }
      await().until(() -> query("192.0.2.60", "SELECT * { }").statusCode() == 200);
      ReflectionTestUtils.setField(largeResponses, "room", before);
    }
  }

  @Test
  @DisplayName("AC-5.10 the log has a keyed hash of a query, its form and its size, not its text")
  void logsHash(CapturedOutput output) throws Exception {
    String query = "SELECT ?confidential { ?confidential ?p 'confidential' }";
    query("192.0.2.71", query);
    http.post("/sparql", "application/sparql-query", query);
    http.post("/sparql", "application/x-www-form-urlencoded", "query=" + encode(query));
    http.get("/sparql?query=" + encode("ASK { } # confidential"), "Accept", "*/*");
    http.get("/sparql?query=" + encode("ASK confidential"), "Accept", "*/*");

    // An entry is written after its response, so one of another test can still come in between
    String hashes =
        String.join("|", hash(query), hash("ASK { } # confidential"), hash("ASK confidential"));
    Pattern own = Pattern.compile(hashes);
    List<String> entries =
        await()
            .until(
                () -> output.toString().lines().filter(own.asPredicate()).toList(),
                lines -> lines.size() == 5);
    assertThat(entries.subList(0, 3))
        .allSatisfy(
            entry ->
                assertThat(entry)
                    .contains("\"query_hash\":\"" + hash(query) + "\"")
                    .contains("\"query_form\":\"select\"", "\"results\":10000")
                    .containsPattern("\"event\":\\{\"duration\":\\d+}"));
    assertThat(entries.get(3))
        .contains("\"query_form\":\"ask\"", "\"results\":1", hash("ASK { } # confidential"));
    assertThat(entries.get(4))
        .contains(hash("ASK confidential"))
        .doesNotContain("query_form", "\"results\"");
    assertThat(output.toString()).doesNotContain("confidential", "a-secret-of-the-test");
  }

  @Test
  @DisplayName("AC-5.10 neither an odd IRI nor an ampersand brings a query into the log")
  void hidesQueryInEveryLog(CapturedOutput output) {
    for (String iri :
        List.of(
            "http://h/%zzconfidential",
            "http://h/a/../confidential",
            "HTTP://h/confidential",
            "http://h:80/confidential",
            "http://h:x/confidential",
            "http://confidential_h/",
            "http://user:confidential@h/",
            "urn:x",
            "urn:x:confidential#a#b",
            "file:confidential",
            "confidential",
            "x-confidential:a",
            "http://[confidential/")) {
      query("192.0.2.81", "PREFIX a: <" + iri + "> ASK { <" + iri + "> a:b <" + iri + "> }");
    }
    http.get("/sparql?query=ASK%7BFILTER(1=1&&%22confidential%22=%22x%22)%7D", "Accept", "*/*");
    http.get("/sparql?confidential&query=ASK%7B%7D&_format=json", "Accept", "*/*");

    await().until(() -> output.toString().contains("GET /sparql?*&query&_format=json 200"));
    assertThat(output.toString())
        .contains("GET /sparql?query&*&* 400")
        .doesNotContain("confidential");
  }

  private static String hash(String query) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("a-secret-of-the-test".getBytes(), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(query.getBytes(StandardCharsets.UTF_8)));
  }

  /** Sends a query that the data source holds, without waiting for the answer. */
  private void start(String client) {
    waiting.add(
        CompletableFuture.supplyAsync(() -> query(client, HOLD), Thread::startVirtualThread));
  }

  private HttpResponse<String> query(String client, String query) {
    return from(client, "/sparql?query=" + encode(query));
  }

  private HttpResponse<String> from(String client, String path) {
    return http.exchange("GET", HOST, path, "X-Forwarded-For", client);
  }

  private static void send(Socket socket, String client, String query) throws IOException {
    String request =
        "GET /sparql?query=%s HTTP/1.1\r\nHost: %s\r\nX-Forwarded-For: %s\r\n\r\n"
            .formatted(encode(query), HOST, client);
    socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
  }

  private static String encode(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }
}
