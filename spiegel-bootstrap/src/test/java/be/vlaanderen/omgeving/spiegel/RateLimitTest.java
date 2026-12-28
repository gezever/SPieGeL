package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import java.net.http.HttpResponse;
import java.time.Duration;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Story 5 of feature 002: get a fair share. Every test has clients of its own, whose addresses the
 * test reports as the reverse proxy would.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:rate-limits.yml")
@ExtendWith(OutputCaptureExtension.class)
class RateLimitTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  private static final String DOCUMENT = "/slow/doc/organisatie/42";
  private static final int BURST = 3;

  @LocalServerPort private int port;
  @MockitoSpyBean private RateLimitPort limits;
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
  @DisplayName("AC-5.1, AC-5.2 what exceeds the burst gets 429, until Retry-After is over")
  void refusesUntilRetryAfter() {
    String client = "192.0.2.1";
    for (int i = 0; i < 10; i++) {
      assertThat(get(client, "/doc/organisatie/42").statusCode()).isEqualTo(200);
    }
    STORE.queries().clear();

    var refused = get(client, "/doc/organisatie/7");

    assertProblem(refused, 429, "rate-limited");
    assertThat(header(refused, "Retry-After")).isEqualTo("1");
    assertThat(header(refused, "Cache-Control")).isEqualTo("no-store");
    assertThat(STORE.requestCount()).isZero();

    await().pollDelay(Duration.ofSeconds(1)).until(() -> true);
    assertThat(get(client, "/doc/organisatie/7").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName(
      "AC-5.3, AC-5.4 the limit is that of one client, one domain and one kind of endpoint")
  void countsApart() {
    String client = "192.0.2.2";
    exhaust(client);

    assertThat(get("192.0.2.3", DOCUMENT).statusCode()).isEqualTo(200);
    assertThat(get(client, "/slow/id/organisatie/42").statusCode()).isEqualTo(303);
    assertThat(get(client, "/doc/organisatie/42").statusCode()).isEqualTo(200);
    assertRefused(client, DOCUMENT);
  }

  @Test
  @DisplayName("AC-5.1 a redirect has a limit as well")
  void limitsRedirects() {
    String client = "192.0.2.4";
    for (int i = 0; i < 2; i++) {
      assertThat(get(client, "/id/organisatie/42").statusCode()).isEqualTo(303);
    }

    var refused = get(client, "/id/organisatie/42");

    assertProblem(refused, 429, "rate-limited");
    assertThat(header(refused, "Retry-After")).isIn("59", "60");
  }

  @Test
  @DisplayName("AC-5.5 only the address that the proxy adds counts, not what the client sent")
  void usesAddressOfProxy() {
    for (int i = 0; i < BURST; i++) {
      assertThat(get("198.51.100." + i + ", 192.0.2.5", DOCUMENT).statusCode()).isEqualTo(200);
    }

    assertRefused("198.51.100.9, 192.0.2.5", DOCUMENT);
    assertThat(get("198.51.100.1", DOCUMENT).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-5.6 the addresses of one IPv6 /64 network are one client")
  void countsNetworkAsOne() {
    for (int i = 0; i < BURST; i++) {
      assertThat(get("2001:db8:1:2:" + i + "::1", DOCUMENT).statusCode()).isEqualTo(200);
    }

    assertRefused("2001:db8:1:2:ffff::9", DOCUMENT);
    assertThat(get("2001:db8:1:3::1", DOCUMENT).statusCode()).isEqualTo(200);
  }

  @ParameterizedTest
  @CsvSource({
    "192.0.2.10, GET, unknown.example, /doc/organisatie/42, 404",
    "192.0.2.11, GET, data.example.org, /slow/nothing, 404",
    "192.0.2.12, GET, data.example.org, /slow/doc/organisatie/42;x=1, 404",
    "192.0.2.13, GET, data.example.org, /slow/doc/organisatie/42%2Ettl, 404",
    "192.0.2.14, GET, data.example.org, /admin/health, 200",
    "192.0.2.15, GET, data.example.org, /error, 404",
  })
  @DisplayName("AC-5.7 what matches no domain or endpoint does not count, nor does the health")
  void ignoresOtherRequests(String client, String method, String host, String path, int status) {
    for (int i = 0; i < 12; i++) {
      var response = http.exchange(method, host, path, "X-Forwarded-For", client);
      assertThat(response.statusCode()).isEqualTo(status);
    }

    exhaust(client);
  }

  @ParameterizedTest
  @CsvSource({
    "192.0.2.20, HEAD, /slow/doc/organisatie/42, 200",
    "192.0.2.21, POST, /slow/doc/organisatie/42, 405",
    "192.0.2.22, GET, /slow/doc/organisatie/999, 404",
    "192.0.2.23, GET, /slow/doc/organisatie/42?_format=none, 406",
    "192.0.2.24, GET, /slow/doc/organisatie/42.ttl, 200",
  })
  @DisplayName("AC-5.9 a request for an endpoint counts, whatever its method and its answer")
  void countsEveryAnswer(String client, String method, String path, int status) {
    for (int i = 0; i < BURST; i++) {
      var response = http.send(method, HOST, path, "X-Forwarded-For", client);
      assertThat(response.statusCode()).isEqualTo(status);
    }

    assertRefused(client, DOCUMENT);
  }

  @Test
  @DisplayName("AC-5.9 a 304 counts")
  void countsNotModified() {
    String client = "192.0.2.25";
    String tag = header(get(client, DOCUMENT), "ETag");
    for (int i = 1; i < BURST; i++) {
      var response = http.get(DOCUMENT, "X-Forwarded-For", client, "If-None-Match", tag);
      assertThat(response.statusCode()).isEqualTo(304);
    }

    assertProblem(
        http.get(DOCUMENT, "X-Forwarded-For", client, "If-None-Match", tag), 429, "rate-limited");
  }

  @Test
  @DisplayName("AC-5.7 the preflight request of a browser does not count")
  void ignoresPreflight() {
    String client = "192.0.2.26";
    for (int i = 0; i < 5; i++) {
      var response =
          http.send(
              "OPTIONS",
              HOST,
              DOCUMENT,
              "X-Forwarded-For",
              client,
              "Origin",
              "https://other.example",
              "Access-Control-Request-Method",
              "GET");
      assertThat(response.statusCode()).isEqualTo(204);
    }

    exhaust(client);
  }

  @Test
  @DisplayName("AC-5.11 no address and no counter is in the log")
  void logsNoAddress(CapturedOutput output) {
    exhaust("203.0.113.77");
    exhaust("2001:db8:77:88::1");

    await().until(() -> output.toString().contains("\"status_code\":429"));
    assertThat(output.toString())
        .doesNotContain("203.0.113", "2001:db8", "127.0.0.1")
        .doesNotContainIgnoringCase("remaining", "burst", "count");
  }

  @Test
  @DisplayName("Reliability: if the limits cannot be checked, the request is answered")
  void answersWhenLimitsFail(CapturedOutput output) {
    doThrow(new IllegalStateException("no counters")).when(limits).count(any(), any(), any());

    for (int i = 0; i < BURST + 1; i++) {
      assertThat(get("192.0.2.30", DOCUMENT).statusCode()).isEqualTo(200);
    }

    assertThat(output).contains("The limits per client cannot be checked", "no counters");
  }

  @Test
  @DisplayName("AC-5.10 a proxy that is configured gives no warning")
  void trustsConfiguredProxy(CapturedOutput output) {
    get("192.0.2.31", DOCUMENT);

    assertThat(output).doesNotContain("X-Forwarded-For");
  }

  private HttpResponse<String> get(String forwardedFor, String path) {
    return http.get(path, "X-Forwarded-For", forwardedFor);
  }

  /** Uses the whole limit of a client that has not sent a request yet. */
  private void exhaust(String client) {
    for (int i = 0; i < BURST; i++) {
      assertThat(get(client, DOCUMENT).statusCode()).isEqualTo(200);
    }
    assertRefused(client, DOCUMENT);
  }

  private void assertRefused(String forwardedFor, String path) {
    assertProblem(get(forwardedFor, path), 429, "rate-limited");
  }
}
