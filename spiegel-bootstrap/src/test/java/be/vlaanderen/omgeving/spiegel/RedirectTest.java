package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Problems.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Story 1: look up a thing by its identifier")
class RedirectTest {

  private static final String THING = "https://data.example.org/id/organisatie/42";

  private static StubStore store;
  private static RunningSpiegel spiegel;
  private static RunningSpiegel behindProxy;

  @BeforeAll
  static void start() {
    store = new StubStore("<" + THING + "> <http://purl.org/dc/terms/title> 'Example' .");
    spiegel =
        RunningSpiegel.start(
            """
            spiegel:
              data-sources:
                store: { kind: sparql, url: "%s" }
              tenants:
                example:
                  base: https://data.example.org
                  default-data-source: store
                  endpoints:
                    thing: { kind: redirect, path: "/id/{concept}/{id}", location: "/doc/{concept}/{id}" }
                    number: { kind: redirect, path: "/nr/{id:[0-9]+}", location: "/doc/nr/{id}" }
                    eli: { kind: redirect, path: "/eli/id/{*path}", location: "/eli/doc/{path}" }
                    search: { kind: redirect, path: "/find/{id}", location: "https://other.example/s?q={id}#top" }
            """
                .formatted(store.url()));
    behindProxy =
        RunningSpiegel.start(
            """
            server.tomcat.remoteip.internal-proxies: 127.0.0.1
            spiegel:
              data-sources:
                store: { kind: sparql, url: "%s" }
              tenants:
                by-host:
                  base: https://data.example.org
                  match: { host: data.example.org }
                  default-data-source: store
                by-prefix:
                  base: https://prefix.example.org
                  match: { path-prefix: /example }
                  default-data-source: store
                document-only:
                  base: https://data.example.org
                  match: { host: document.example.org }
                  default-data-source: store
                  endpoints:
                    description: { kind: document, path: "/doc/{concept}/{id}", resource: "{base}/id/{concept}/{id}" }
            """
                .formatted(store.url()));
  }

  @AfterAll
  static void stop() {
    spiegel.close();
    behindProxy.close();
    store.close();
  }

  @BeforeEach
  void reset() {
    store.reset();
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/turtle", "text/html", "*/*", "text/turtle;q=abc"})
  @DisplayName("AC-1.1: an id URI is redirected to its doc URI, for any Accept")
  void redirects(String accept) {
    var response = spiegel.get("/id/organisatie/42", "Accept", accept);

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(location(response)).isEqualTo("https://data.example.org/doc/organisatie/42");
    assertThat(response.body()).isEmpty();
    assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("*");
    assertThat(response.headers().firstValue("Access-Control-Expose-Headers"))
        .hasValue("Link, Location, Content-Location");
  }

  @Test
  @DisplayName("AC-1.2: the redirect does not consult the data")
  void doesNotQuery() {
    assertThat(location(spiegel.get("/id/organisatie/999")))
        .isEqualTo("https://data.example.org/doc/organisatie/999");
    assertThat(store.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.3: the query string is carried over")
  void carriesQueryOver() {
    assertThat(location(spiegel.get("/id/organisatie/42?_format=ttl&a=b%20c")))
        .isEqualTo("https://data.example.org/doc/organisatie/42?_format=ttl&a=b%20c");
    assertThat(location(spiegel.get("/find/42.ttl?a=b")))
        .isEqualTo("https://other.example/s.ttl?q=42&a=b#top");
  }

  @Test
  @DisplayName("AC-1.4: a value that does not match its pattern is not found, without a query")
  void checksPattern() {
    assertThat(location(spiegel.get("/nr/42"))).isEqualTo("https://data.example.org/doc/nr/42");
    assertProblem(spiegel.get("/nr/abc"), 404, "not-found");
    assertThat(store.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.5: behind the proxy, URLs come from the base and not from the request")
  void usesBase() {
    var redirect = behindProxy.get("/id/organisatie/42", "X-Forwarded-Host", "data.example.org");
    var description =
        behindProxy.get("/doc/organisatie/42", "X-Forwarded-Host", "data.example.org");

    assertThat(location(redirect)).isEqualTo("https://data.example.org/doc/organisatie/42");
    assertThat(description.statusCode()).isEqualTo(200);
    assertThat(store.queries()).singleElement().asString().contains("<" + THING + ">");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/id/organisatie/42/",
        "/id/organisatie/",
        "/id/organisatie//42",
        "/id/organisatie/.ttl",
        "/id/../42",
        "/id/%2e%2e/42",
        "/eli/id/a/",
        "/eli/id",
        "/unknown",
        "/"
      })
  @DisplayName("AC-1.6: a path with a trailing slash, or that fits no template, is not found")
  void notFound(String path) {
    assertProblem(spiegel.get(path), 404, "not-found");
  }

  @Test
  @DisplayName("FR-1: a character that a URI does not allow means that nothing matches")
  void refusesIllegalCharacters() {
    assertThat(spiegel.raw("/id/organisatie/a<b>", "localhost"))
        .startsWith("HTTP/1.1 404")
        .contains("problem/not-found");
  }

  @Test
  @DisplayName("AC-1.7: a domain without a redirect endpoint does not redirect")
  void withoutRedirect() {
    String[] host = {"X-Forwarded-Host", "document.example.org"};

    assertProblem(behindProxy.get("/id/organisatie/42", host), 404, "not-found");
    assertThat(behindProxy.get("/doc/organisatie/42", host).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-1.8: a path prefix never appears in a response")
  void hidesPrefix() {
    assertThat(location(behindProxy.get("/example/id/organisatie/42")))
        .isEqualTo("https://prefix.example.org/doc/organisatie/42");

    store.behave(exchange -> StubStore.send(exchange, 200, "text/turtle", "<x:s> <x:p> <x:o> ."));
    var description = behindProxy.get("/example/doc/organisatie/42");
    assertThat(description.headers().firstValue("Content-Location"))
        .hasValue("https://prefix.example.org/doc/organisatie/42.ttl");
    assertThat(description.headers().allValues("Link"))
        .hasSize(5)
        .allSatisfy(
            link -> assertThat(link).startsWith("<https://prefix.example.org/doc/organisatie/42."));
    assertThat(description.body()).doesNotContain("/example/");
    assertThat(store.queries())
        .singleElement()
        .asString()
        .contains("<https://prefix.example.org/id/organisatie/42>");
  }

  @Test
  @DisplayName("AC-1.9: a format suffix is carried over, also after a pattern")
  void carriesSuffixOver() {
    assertThat(location(spiegel.get("/id/organisatie/42.ttl")))
        .isEqualTo("https://data.example.org/doc/organisatie/42.ttl");
    assertThat(location(spiegel.get("/nr/42.jsonld")))
        .isEqualTo("https://data.example.org/doc/nr/42.jsonld");
    assertThat(location(spiegel.get("/eli/id/besluit/2026/1.rdf?x=1")))
        .isEqualTo("https://data.example.org/eli/doc/besluit/2026/1.rdf?x=1");
    assertProblem(spiegel.get("/nr/abc.ttl"), 404, "not-found");
  }

  @Test
  @DisplayName("AC-1.10: a forwarded host from an address that is no proxy is ignored")
  void ignoresForwardedHostOfOthers() {
    String yaml =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "%s" }
          tenants:
            example:
              base: https://data.example.org
              match: { host: data.example.org }
              default-data-source: store
        """
            .formatted(store.url());
    try (var unproxied = RunningSpiegel.start(yaml)) {
      assertThat(
              unproxied.raw(
                  "/id/organisatie/42", "internal-node", "X-Forwarded-Host: data.example.org"))
          .startsWith("HTTP/1.1 404")
          .contains("problem/not-found");
      assertThat(unproxied.raw("/id/organisatie/42", "data.example.org"))
          .startsWith("HTTP/1.1 303");
    }
  }

  @Test
  @DisplayName("AC-2.8: a request for no domain is not found")
  void unknownDomain() {
    assertProblem(
        behindProxy.get("/id/organisatie/42", "X-Forwarded-Host", "unknown.example.org"),
        404,
        "not-found");
    assertProblem(behindProxy.get("/id/organisatie/42"), 404, "not-found");
  }

  @Test
  @DisplayName("AC-5.9: a single domain without a match answers for any host name")
  void singleDomain() {
    assertThat(spiegel.raw("/id/organisatie/42", "anything.example"))
        .startsWith("HTTP/1.1 303")
        .contains("Location: https://data.example.org/doc/organisatie/42\r\n");
  }

  private static String location(HttpResponse<String> response) {
    return response.headers().firstValue("Location").orElseThrow();
  }
}
