package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 1 of feature 001: look up a thing by its identifier. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:one-domain.yml")
class RedirectTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  @LocalServerPort private int port;
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.url", STORE::url);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
  }

  @AfterEach
  void noQueryIsEverSent() {
    assertThat(STORE.requestCount()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/turtle", "text/html", "*/*", "image/png", "not a media type"})
  @DisplayName("AC-1.1, AC-1.2 an id URI redirects with 303, for any Accept and without a query")
  void redirectsToDocument(String accept) {
    var response = http.get("/id/organisatie/42", "Accept", accept);

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location"))
        .isEqualTo("https://data.example.org/doc/organisatie/42");
    assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(header(response, "Access-Control-Expose-Headers"))
        .contains("Link", "Location", "Content-Location");
    assertThat(response.body()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    // AC-1.3 the query string is carried over
    "/id/organisatie/42?_format=ttl, https://data.example.org/doc/organisatie/42?_format=ttl",
    "/id/organisatie/42?a=%20b&c, https://data.example.org/doc/organisatie/42?a=%20b&c",
    // AC-1.9 and so is a format suffix
    "/id/organisatie/42.ttl, https://data.example.org/doc/organisatie/42.ttl",
    "/id/organisatie/42.jsonld?x=1, https://data.example.org/doc/organisatie/42.jsonld?x=1",
    "/id/organisatie/42.json, https://data.example.org/doc/organisatie/42.json",
    "/number/organisatie/42.rj, https://data.example.org/doc/organisatie/42.rj",
    "/eli/besluit/2026/1.nt, https://data.example.org/doc/eli/besluit/2026/1.nt",
    // a dot that is not a format suffix belongs to the value
    "/id/organisatie/a.b, https://data.example.org/doc/organisatie/a.b",
    // values are passed on as they were sent
    "/id/organisatie/a%20b%2C(c), https://data.example.org/doc/organisatie/a%20b%2C(c)",
    "/id/organisatie/a%3E, https://data.example.org/doc/organisatie/a%3E",
    "/id/organisatie/a%2Fb, https://data.example.org/doc/organisatie/a%2Fb",
    "/id/organisatie/a%2fb.ttl, https://data.example.org/doc/organisatie/a%2fb.ttl",
    "/id/organisatie/a%5Cb, https://data.example.org/doc/organisatie/a%5Cb",
    "/id/organisatie/..%2F42, https://data.example.org/doc/organisatie/..%2F42",
    "/eli/besluit/2026%2F1, https://data.example.org/doc/eli/besluit/2026%2F1",
    "/eli/besluit/2026/1, https://data.example.org/doc/eli/besluit/2026/1",
    // the most specific endpoint wins
    "/id/emissie/5, https://data.example.org/emission/5",
    "/id/emissie/5.ttl, https://data.example.org/emission/5.ttl",
    // a location can be anywhere, and have a query and a fragment of its own
    "/elsewhere/5.ttl?x=1, https://other.example/find.ttl?id=5&x=1#top",
  })
  @DisplayName("AC-1.3, AC-1.9 the query string and a format suffix are carried over")
  void fillsInLocation(String path, String location) {
    var response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location")).isEqualTo(location);
  }

  @ParameterizedTest
  @CsvSource({
    "/elsewhere/5&view=none, https://other.example/find?id=5%26view%3Dnone#top",
    "/elsewhere/5%26view%3dnone, https://other.example/find?id=5%26view%3dnone#top",
    "/elsewhere/a+b, https://other.example/find?id=a%2Bb#top",
    "/elsewhere/a%23b, https://other.example/find?id=a%23b#top",
    "/elsewhere/a%0d%0aX:1, https://other.example/find?id=a%0d%0aX%3A1#top",
    "/product/a&b/c+d, https://products.example.org/product/a&b/c+d?from=a%26b%2Fc%2Bd",
  })
  @DisplayName("Feature 009, AC-5.3 a value stays one value in the query of a location")
  void keepsValuesApart(String path, String location) {
    var response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location")).isEqualTo(location);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/product/%2e%2e",
        "/product/%2E%2e.ttl",
        "/product/a/%2e",
        "/product/a/.%2e/b",
        "/product/..%2fadmin",
        "/product/a%5c%2e%2e%5cb",
        "/elsewhere/%2e%2e",
        "/application/viewer/..%2f5",
      })
  @DisplayName("Feature 009, AC-5.2 a value cannot lead to another part of another host")
  void refusesDotSegments(String path) {
    assertProblem(http.get(path), 404, "not-found");
  }

  @ParameterizedTest
  @CsvSource({
    "/written/..%2F42, https://DATA.example.org:443/doc/..%2F42",
    // two dots in a name, and what a browser does not read as a dot
    "/product/a..b, https://products.example.org/product/a..b?from=a..b",
    "/product/%252e%252e, https://products.example.org/product/%252e%252e?from=%252e%252e",
    "/application/viewer-2/5, https://viewer-2.apps.example.org/view/5",
    "/application/viewer/5.ttl?x=1, https://viewer.apps.example.org/view/5.ttl?x=1",
  })
  @DisplayName("Feature 009, AC-4.8, AC-5.2 other values are passed on, also into the host")
  void passesOnOtherValues(String path, String location) {
    var response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location")).isEqualTo(location);
  }

  @Test
  @DisplayName("Feature 009 a location that does not fit in the headers gives 400")
  void refusesLongLocation() {
    for (int length = 1_900; length <= 7_800; length += 100) {
      var encoded = http.get("/elsewhere/" + ",".repeat(length));
      var asSent = http.get("/id/organisatie/" + "a".repeat(length));

      assertThat(encoded.statusCode()).as("%d", length).isEqualTo(length <= 2_300 ? 303 : 400);
      assertThat(asSent.statusCode()).as("%d", length).isEqualTo(length <= 6_900 ? 303 : 400);
    }
    assertProblem(http.get("/elsewhere/" + ",".repeat(3_000)), 400, "invalid-request");
    // Also when only the query string makes it long
    assertProblem(
        http.get("/elsewhere/" + ",".repeat(2_000) + "?x=" + "a".repeat(1_500)),
        400,
        "invalid-request");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/application/evil.example%2F/5",
        "/application/evil.example/5",
        "/application/evil%2Eexample%23/5",
        "/application/user@evil/5",
        "/application/evil:80/5",
        "/application/-viewer/5",
        "/application/viewer-/5",
        "/application/%76iewer/5",
      })
  @DisplayName("Feature 009, AC-5.1, AC-5.7 a value in the host is one name")
  void refusesOtherHosts(String path) {
    assertProblem(http.get(path), 404, "not-found");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/number/organisatie/abc",
        "/number/organisatie/abc.ttl",
        "/id/organisatie/42/",
        "/id/organisatie/",
        "/id//42",
        "/eli/besluit/",
        "/eli",
        "/eli/",
        "/eli/.ttl",
        "/id/organisatie/.ttl",
        "/id/organisatie/42%2Ettl",
        "/number/organisatie/42;x=1",
        "/number/organisatie/4%2F2",
        "/id%2Forganisatie/42",
        "/",
        "/error",
        "/nothing"
      })
  @DisplayName("AC-1.4, AC-1.6 a path that no endpoint answers gives 404, also with a final slash")
  void answersNotFound(String path) {
    assertProblem(http.get(path), 404, "not-found");
  }

  @Test
  @DisplayName("AC-1.5 the location comes from the configured base, not from the request")
  void usesConfiguredBase() {
    var response =
        http.send(
            "GET",
            "internal-node:8080",
            "/id/organisatie/42",
            "X-Forwarded-Host",
            HOST,
            "X-Forwarded-Proto",
            "http");

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location"))
        .isEqualTo("https://data.example.org/doc/organisatie/42");
  }

  @Test
  @DisplayName("AC-3.10 HEAD gives the same status and headers as GET")
  void answersHead() {
    var response = http.send("HEAD", HOST, "/id/organisatie/42");

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location"))
        .isEqualTo("https://data.example.org/doc/organisatie/42");
  }
}
