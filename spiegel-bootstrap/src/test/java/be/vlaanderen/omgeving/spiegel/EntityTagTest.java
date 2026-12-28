package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 1 of feature 002: check whether my copy is still current. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:entity-tags.yml")
@ExtendWith(OutputCaptureExtension.class)
class EntityTagTest {

  private static final List<String> FORMATS = List.of("html", "ttl", "jsonld", "nt", "rdf", "rj");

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

  @Test
  @DisplayName("AC-1.1, AC-1.5 every format has a weak tag of its own, and the domain's max-age")
  void sendsTags() {
    Set<String> tags = new HashSet<>();
    for (String format : FORMATS) {
      var response = http.get("/doc/organisatie/42." + format);
      assertThat(header(response, "ETag")).matches("W/\"[A-Za-z0-9_-]{16}\"");
      assertThat(directives(response))
          .containsExactlyInAnyOrder("public", "max-age=120", "must-revalidate");
      tags.add(header(response, "ETag"));
    }
    assertThat(tags).hasSize(6);

    // The same graph and version, but another URL
    tags.add(tag("/doc/organisatie/7.ttl"));
    tags.add(tag("/variant/a/42.ttl"));
    tags.add(tag("/variant/b/42.ttl"));
    assertThat(tags).hasSize(9);
    assertThat(tag("/doc/organisatie/42")).isEqualTo(tag("/doc/organisatie/42.ttl"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/doc/organisatie/42",
        "/doc/organisatie/42.jsonld",
        "/doc/organisatie/42?_format=rdf",
        "/fixed/doc/organisatie/42"
      })
  @DisplayName("AC-1.2, AC-1.9 the current tag gives 304 with the headers of the 200, and no body")
  void answersNotModified(String path) {
    for (String method : List.of("GET", "HEAD")) {
      var full = http.get(path, "Accept", "text/turtle");
      STORE.queries().clear();

      var response =
          http.send(
              method, HOST, path, "Accept", "text/turtle", "If-None-Match", header(full, "ETag"));

      assertThat(response.statusCode()).isEqualTo(304);
      assertThat(response.body()).isEmpty();
      for (String name : List.of("ETag", "Cache-Control", "Vary", "Content-Location", "Link")) {
        assertThat(response.headers().allValues(name))
            .as(name)
            .isEqualTo(full.headers().allValues(name));
      }
      assertThat(header(full, "ETag")).isNotNull();
      assertThat(STORE.requestCount()).isZero();
    }
  }

  @Test
  @DisplayName("AC-1.4 under a new data version, the old tag gives the new description")
  void answersNewVersion(CapturedOutput output) {
    STORE.setVersion("one");
    await().until(() -> output.toString().contains("has data version 'one'"));
    String old = tag("/versioned/1");

    STORE.setVersion("two");
    await().until(() -> output.toString().contains("has data version 'two'"));

    var response = http.get("/versioned/1", "If-None-Match", old);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"two\"");
    assertThat(header(response, "ETag")).isNotEqualTo(old);
  }

  @Test
  @DisplayName("AC-1.5 the tag of another format or URL gives 200")
  void refusesTagOfOtherFormat() {
    String tag = tag("/doc/organisatie/42.nt");

    for (String path :
        List.of("/doc/organisatie/42.ttl", "/doc/organisatie/7.nt", "/variant/a/42.nt")) {
      assertThat(http.get(path, "If-None-Match", tag).statusCode()).isEqualTo(200);
    }
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      value = {
        "`\"a\", TAG, W/\"b\"`, 304",
        "STRONG, 304",
        "*, 304",
        "`\"a\", W/\"b\"`, 200",
        "abc, 200",
        "W/\"unclosed, 200",
        "`,,`, 200"
      })
  @DisplayName("AC-1.7 several tags, a tag without W/ and * match; what is no tag is ignored")
  void readsTags(String condition, int status) {
    for (String path : List.of("/doc/organisatie/42", "/fixed/doc/organisatie/42")) {
      String tag = tag(path);
      String sent = condition.replace("TAG", tag).replace("STRONG", tag.substring(2));

      for (String method : List.of("GET", "HEAD")) {
        var response = http.send(method, HOST, path, "If-None-Match", sent);

        assertThat(response.statusCode()).as(sent).isEqualTo(status);
        assertThat(header(response, "ETag")).isEqualTo(tag);
        assertThat(response.body().isEmpty()).isEqualTo(status == 304 || method.equals("HEAD"));
      }
    }
  }

  @Test
  @DisplayName("AC-1.7 * for a resource that does not exist gives 404, stored or not")
  void answersNotFoundForAnyTag() {
    for (int i = 0; i < 2; i++) {
      assertProblem(http.get("/doc/organisatie/999", "If-None-Match", "*"), 404, "not-found");
    }
  }

  @Test
  @DisplayName("AC-1.8 the tag of the format that takes the place of RDF/XML gives 304")
  void comparesAfterFallingBack() {
    String accept = "application/rdf+xml, text/turtle;q=0.5";
    var full = http.get("/doc/organisatie/43", "Accept", accept);
    assertThat(header(full, "Content-Type")).isEqualTo("text/turtle");

    var response =
        http.get("/doc/organisatie/43", "Accept", accept, "If-None-Match", header(full, "ETag"));

    assertThat(response.statusCode()).isEqualTo(304);
    assertThat(header(response, "ETag")).isEqualTo(tag("/doc/organisatie/43.ttl"));
    assertThat(header(response, "Content-Location")).endsWith("/doc/organisatie/43.ttl");
    assertThat(header(response, "Vary")).isEqualTo("Accept");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/doc/organisatie/42", "/doc/organisatie/43", "/doc/organisatie/999", "/id/a/1"})
  @DisplayName("AC-1.9 HEAD gives the status and headers of GET, with every condition")
  void answersHead(String path) {
    String accept = "application/rdf+xml, text/turtle;q=0.5";
    String tag = header(http.get(path, "Accept", accept), "ETag");
    for (String condition : List.of("\"other\"", "*", tag == null ? "\"none\"" : tag)) {
      var get = http.get(path, "Accept", accept, "If-None-Match", condition);
      var head = http.send("HEAD", HOST, path, "Accept", accept, "If-None-Match", condition);

      assertThat(head.statusCode()).isEqualTo(get.statusCode());
      assertThat(headers(head)).isEqualTo(headers(get));
      assertThat(head.body()).isEmpty();
    }
  }

  @Test
  @DisplayName("AC-1.10 a script on another site may read the tag and when to try again")
  void exposesHeaders() {
    for (String path : List.of("/doc/organisatie/42", "/id/a/1", "/nothing")) {
      assertThat(header(http.get(path), "Access-Control-Expose-Headers").split(", "))
          .contains("ETag", "Retry-After", "Link", "Location", "Content-Location");
    }
  }

  @Test
  @DisplayName("AC-2.3 with a fixed lifetime, a tag holds for as long as the description is stored")
  void bindsTagToStoredDescription() {
    String path = "/fixed/doc/organisatie/8";
    String tag = tag(path);
    assertThat(http.get(path, "If-None-Match", tag).statusCode()).isEqualTo(304);

    await().pollDelay(Duration.ofMillis(1_100)).until(() -> true);

    var response = http.get(path, "If-None-Match", tag);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "ETag")).isNotEqualTo(tag);
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @ParameterizedTest
  @CsvSource({
    "data.example.org, /id/organisatie/42, 303, 120",
    "data.example.org, /doc/organisatie/999, 404, 120",
    "data.example.org, /nothing, 404, 120",
    "data.example.org, /doc/organisatie/42/, 404, 120",
    "data.example.org, /WEB-INF/x, 404, 120",
    "data.example.org, /fixed/nothing, 404, 60",
    "unknown.example, /id/organisatie/42, 404, 60",
    "unknown.example, /error, 404, 60",
  })
  @DisplayName("FR-3 a redirect and every 404 have the domain's max-age, or else the shared one")
  void sendsMaxAge(String host, String path, int status, int maxAge) {
    var response = http.send("GET", host, path);

    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(directives(response)).containsExactlyInAnyOrder("public", "max-age=" + maxAge);
    assertThat(header(response, "ETag")).isNull();
  }

  private String tag(String path) {
    return header(http.get(path), "ETag");
  }

  private static List<String> directives(HttpResponse<?> response) {
    return List.of(header(response, "Cache-Control").split(", "));
  }

  private static Map<String, List<String>> headers(HttpResponse<?> response) {
    Map<String, List<String>> headers = new HashMap<>(response.headers().map());
    headers.remove("date");
    // Says how a body is sent, and a response to HEAD has none
    headers.remove("transfer-encoding");
    // Tomcat adds it to the empty response to GET, and may leave it out for HEAD (RFC 9110, 8.6)
    headers.remove("content-length", List.of("0"));
    return headers;
  }
}
