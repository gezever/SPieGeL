package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Problems.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import be.vlaanderen.omgeving.spiegel.configuration.InvalidConfigurationException;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelConfiguration;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@DisplayName("Story 5: describe a domain with configuration only")
class ConfigurationTest {

  private static final String ONE_TENANT =
      """
      spiegel:
        data-sources:
          store: { kind: sparql, url: "http://127.0.0.1:1/sparql" }
        tenants:
          example:
            base: https://data.example.org
            default-data-source: store
      """;

  private static StubStore store;

  @BeforeAll
  static void start() {
    store =
        new StubStore(
            Rdf.PREFIXES
                + """
                :42 rdfs:label "Forty-two" .
                <https://data.example.org/id/emissie/5> rdfs:label "Five" .
                """);
  }

  @AfterAll
  static void stop() {
    store.close();
  }

  @BeforeEach
  void reset() {
    store.reset();
  }

  @Test
  @DisplayName("AC-5.1, AC-5.5: without endpoints, a tenant gets the defaults")
  void defaults() {
    try (var spiegel =
        RunningSpiegel.start(ONE_TENANT.replace("http://127.0.0.1:1/sparql", store.url()))) {
      assertThat(spiegel.get("/id/organisatie/42").statusCode()).isEqualTo(303);
      assertThat(spiegel.get("/doc/organisatie/42").statusCode()).isEqualTo(200);
      assertThat(spiegel.get("/doc/emissie/5").statusCode()).isEqualTo(200);
      assertProblem(spiegel.get("/sparql"), 404, "not-found");
      assertProblem(spiegel.get("/"), 404, "not-found");
      assertThat(spiegel.get("/admin/health").statusCode()).isEqualTo(200);
      assertThat(spiegel.bean(SpiegelConfiguration.class).dataSources())
          .singleElement()
          .satisfies(source -> assertThat(source.timeout()).isEqualTo(Duration.ofSeconds(10)));
    }
  }

  @Test
  @DisplayName("AC-5.2, AC-5.8, AC-5.12: which queries describe a resource")
  void choosesQueries() {
    String configuration =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "%s" }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              profiles:
                default: { queries: [ "# of the tenant\\nCONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }" ] }
              endpoints:
                description: { kind: document, path: "/doc/{concept}/{id}", resource: "{base}/id/{concept}/{id}" }
                emissie:
                  kind: document
                  path: /doc/emissie/{id}
                  resource: "{base}/id/emissie/{id}"
                  default-profile: full
                  profiles:
                    summary: { queries: [ "# summary\\nCONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }" ] }
                    full: { queries: [ "# full\\nCONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }" ] }
                one:
                  kind: document
                  path: /one/{id}
                  resource: "{base}/id/organisatie/{id}"
                  profiles:
                    only: { queries: [ "# only\\nCONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }" ] }
        """;
    try (var spiegel = RunningSpiegel.start(configuration.formatted(store.url()))) {
      assertQuery(spiegel, "/doc/emissie/5", "# full");
      assertQuery(spiegel, "/doc/emissie/5.ttl", "# full");
      assertQuery(spiegel, "/doc/organisatie/42", "# of the tenant");
      assertQuery(spiegel, "/one/42", "# only");
    }
  }

  private static void assertQuery(RunningSpiegel spiegel, String path, String expected) {
    store.reset();
    assertThat(spiegel.get(path).statusCode()).isEqualTo(200);
    assertThat(store.queries()).singleElement().asString().startsWith(expected);
  }

  @Test
  @DisplayName("NFR-SEC-01: a data source is read with its own account")
  void usesCredentials() {
    store.behave(
        exchange -> {
          String expected = "Basic cmVhZGVyOnMzY3JldA=="; // reader:s3cret
          if (expected.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
            StubStore.send(exchange, 200, "text/turtle", "<x:s> <x:p> <x:o> .");
          } else {
            // A store that also answers without an account does not ask for one.
            StubStore.send(exchange, 200, "text/turtle", "");
          }
        });
    String configuration =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "%s", credential-key: example-public }
          tenants:
            example: { base: "https://data.example.org", default-data-source: store }
        """;
    try (var spiegel =
        RunningSpiegel.start(
            configuration.formatted(store.url()),
            "--spiegel.credentials.example-public.username=reader",
            "--spiegel.credentials.example-public.password=s3cret")) {
      assertThat(spiegel.get("/doc/organisatie/42").statusCode()).isEqualTo(200);
      assertThat(spiegel.bean(SpiegelConfiguration.class).toString())
          .contains("reader")
          .doesNotContain("s3cret");
    }
  }

  @ParameterizedTest
  @CsvSource({
    "/doc/{concept}/summary-all, '/doc/emissie/{id:[a-z-]+}', /doc/emissie/summary-all",
    "/doc/{concept}/connections, '/doc/emissie/{id:[a-z]+}', /doc/emissie/connections",
    "/doc/{concept}/x, '/doc/emissie/{id:[a-z]+}', /doc/emissie/x"
  })
  @DisplayName("FR-EP-03: a path with a format suffix has the same endpoint as without")
  void suffixKeepsEndpoint(String one, String other, String path) {
    String configuration =
        """
        spiegel:
          tenants:
            example:
              base: https://data.example.org
              endpoints:
                one: { kind: redirect, path: "%s", location: /one }
                other: { kind: redirect, path: "%s", location: /other }
        """;
    try (var spiegel = RunningSpiegel.start(configuration.formatted(one, other))) {
      String location = spiegel.get(path).headers().firstValue("Location").orElseThrow();

      for (String suffix : List.of(".ttl", ".nt", ".rdf", ".jsonld", ".rj")) {
        assertThat(spiegel.get(path + suffix).headers().firstValue("Location"))
            .hasValue(location + suffix);
      }
    }
  }

  @Test
  @DisplayName("Without a configured tenant, SPieGeL does not start")
  void needsTenant() {
    assertThat(violations(""))
        .containsExactly("spiegel.tenants: at least one tenant must be configured");
  }

  @Test
  @DisplayName("AC-5.4, AC-5.7, AC-5.10, AC-5.11: every violation is named, with its endpoint")
  void namesEveryViolation() {
    assertThat(
            violations(
                """
                spiegel:
                  data-sources:
                    store: { kind: sparql, url: "http://127.0.0.1:1/sparql", credential-key: missing }
                    other: { kind: ldap, url: "ftp://x/y", timeout: 0s }
                    no-url: { kind: sparql }
                  tenants:
                    example:
                      base: https://data.example.org/
                      default-data-source: store
                      profiles: { summary: { queries: [ "q" ] } }
                      endpoints:
                        no-path: { kind: redirect, location: "/doc/x" }
                        no-kind: { path: "/k/{id}" }
                        bad-pattern: { kind: document, path: "/a/{id:[0-9}", resource: "{base}/id/{id}" }
                        no-resource: { kind: document, path: "/b/{id}" }
                        unknown-variable: { kind: redirect, path: "/c/{id}", location: "/doc/{name}" }
                        unknown-source: { kind: document, path: "/d/{id}", resource: "{base}/id/{id}", data-source: nowhere }
                        sparql: { kind: sparql, path: /sparql }
                        invented: { kind: invented, path: /invented }
                        several: { kind: document, path: "/e/{id}", resource: "{base}/id/{id}", profiles: { a: { queries: [ "q" ] }, b: { queries: [ "q" ] } } }
                        wrong-default: { kind: document, path: "/f/{id}", resource: "{base}/id/{id}", default-profile: full }
                        no-queries: { kind: document, path: "/g/{id}", resource: "{base}/id/{id}", profiles: { a: { queries: [] } } }
                        moved: { kind: redirect, path: "/h/{id}", location: "/doc/{id}", status: 301, data-source: store }
                        fragments: { kind: document, path: "/i/{id}", resource: "{base}/id/{id}", describes: document-and-fragments }
                """))
        .containsExactlyInAnyOrder(
            "spiegel.dataSources[no-url].url: must not be null",
            "spiegel.tenants[example].endpoints[no-path].path: must not be blank",
            "spiegel.tenants[example].endpoints[no-kind].kind: must not be blank",
            "spiegel.tenants[example].endpoints[no-queries].profiles[a].queries: must not be empty",
            "data source 'store': there are no credentials with the key 'missing'",
            "data source 'other': the kind 'ldap' does not exist; use 'sparql'",
            "data source 'other': the url must be an absolute http or https URL",
            "data source 'other': the timeout must be longer than zero",
            "tenant 'example': the base must be an absolute http or https URL, without a trailing"
                + " slash, query or fragment",
            "tenant 'example': the profile 'summary' is not used; a tenant can only replace"
                + " 'default'",
            "tenant 'example', endpoint 'bad-pattern': the path '/a/{id:[0-9}' the pattern of the"
                + " variable 'id' does not compile: Unclosed character class",
            "tenant 'example', endpoint 'no-resource': needs a resource",
            "tenant 'example', endpoint 'unknown-variable': the location '/doc/{name}' uses the"
                + " variable 'name', which the path does not have",
            "tenant 'example', endpoint 'unknown-source': the data-source 'nowhere' is not"
                + " configured",
            "tenant 'example', endpoint 'sparql': the kind 'sparql' is not available yet",
            "tenant 'example', endpoint 'invented': the kind 'invented' does not exist",
            "tenant 'example', endpoint 'several': has several profiles, and so needs a"
                + " default-profile",
            "tenant 'example', endpoint 'wrong-default': has no profile 'full', its"
                + " default-profile",
            "tenant 'example', endpoint 'moved': data-source does not apply to an endpoint of the"
                + " kind 'redirect'",
            "tenant 'example', endpoint 'moved': the status 301 is not available yet; use 303",
            "tenant 'example', endpoint 'fragments': describes: 'document-and-fragments' is not"
                + " available; use 'resource'");
  }

  @Test
  @DisplayName("AC-5.6: two endpoints that match the same path with equal precedence are refused")
  void refusesConflicts() {
    assertThat(
            violations(
                ONE_TENANT
                    + """
                          endpoints:
                            one: { kind: redirect, path: "/x/{a}/c", location: "/y/{a}" }
                            other: { kind: redirect, path: "/x/b/{z}", location: "/y/{z}" }
                            different: { kind: redirect, path: "/z/b/{z}", location: "/y/{z}" }
                    """))
        .containsExactly(
            "tenant 'example': the endpoints 'one' (/x/{a}/c) and 'other' (/x/b/{z}) can match the"
                + " same path with equal precedence");
  }

  @Test
  @DisplayName("AC-5.9: with several tenants, each needs a match of its own")
  void needsMatch() {
    String tenants =
        """
        spiegel:
          tenants:
            one: { base: "https://one.example", match: { host: one.example }, endpoints: { r: { kind: redirect, path: "/a", location: "/b" } } }
            two: { base: "https://two.example", endpoints: { r: { kind: redirect, path: "/a", location: "/b" } } }
            three: { base: "https://three.example", match: { host: ONE.example }, endpoints: { r: { kind: redirect, path: "/a", location: "/b" } } }
            four: { base: "https://four.example", match: { host: "https://four", path-prefix: "four/" }, endpoints: { r: { kind: redirect, path: "/a", location: "/b" } } }
        """;

    assertThat(violations(tenants))
        .containsExactlyInAnyOrder(
            "tenant 'two': a match is needed when there are several tenants",
            "tenant 'three': has the same match as tenant 'one'",
            "tenant 'four': match.host must be a host name, without a scheme or port",
            "tenant 'four': match.path-prefix must start with '/', and must not end with it");
  }

  @Test
  @DisplayName("A key that does not exist is refused")
  void refusesUnknownKeys() {
    Throwable failure =
        catchThrowable(() -> RunningSpiegel.start(ONE_TENANT + "      defualt-profile: x\n"));

    assertThat(failure).hasStackTraceContaining("spiegel.tenants.example.defualt-profile");
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("AC-5.4: the violations are shown without a stack trace")
  void showsViolations(CapturedOutput output) {
    violations("");

    assertThat(output)
        .contains("The configuration of SPieGeL is not valid")
        .contains("at least one tenant must be configured")
        .doesNotContain("\tat ");
  }

  @ParameterizedTest
  @CsvSource({
    "one.example, /a, https://one.example/x",
    "one.example, /p/a, https://prefix.example/x",
    "both.example, /p/a, https://both.example/x",
    "other.example, /p/a, https://prefix.example/x",
    "other.example, /p/q/a, https://long.example/x"
  })
  @DisplayName("FR-EP-04: a path prefix wins from a host name alone, the most specific match first")
  void findsTenant(String host, String path, String location) {
    String configuration =
        """
        server.tomcat.remoteip.internal-proxies: 127.0.0.1
        spiegel:
          tenants:
            host: { base: "https://one.example", match: { host: one.example }, endpoints: { r: { kind: redirect, path: "/{a}", location: "/x" }, s: { kind: redirect, path: "/{a}/{b}", location: "/wrong" } } }
            prefix: { base: "https://prefix.example", match: { path-prefix: /p }, endpoints: { r: { kind: redirect, path: "/a", location: "/x" } } }
            both: { base: "https://both.example", match: { host: both.example, path-prefix: /p }, endpoints: { r: { kind: redirect, path: "/a", location: "/x" } } }
            long: { base: "https://long.example", match: { path-prefix: /p/q }, endpoints: { r: { kind: redirect, path: "/a", location: "/x" } } }
        """;
    try (var spiegel = RunningSpiegel.start(configuration)) {
      assertThat(spiegel.get(path, "X-Forwarded-Host", host).headers().firstValue("Location"))
          .hasValue(location);
    }
  }

  private static List<String> violations(String yaml) {
    Throwable failure = catchThrowable(() -> RunningSpiegel.start(yaml).close());
    while (failure != null && !(failure instanceof InvalidConfigurationException)) {
      failure = failure.getCause();
    }
    assertThat(failure).as("SPieGeL has to refuse the configuration").isNotNull();
    return ((InvalidConfigurationException) failure).violations();
  }
}
