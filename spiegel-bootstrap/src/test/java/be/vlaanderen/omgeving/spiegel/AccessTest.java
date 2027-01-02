package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.BROWSER;
import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Stories 1 to 3 and 5 of feature 011 over HTTP. Each level has a text of its own in everything
 * that the store has, so that any answer shows whose data it holds.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:access.yml")
@ExtendWith(OutputCaptureExtension.class)
class AccessTest {

  private static final String BASE = "https://data.example.org";
  private static final String NS = "https://example.org/ns/";
  private static final String FORM = "application/x-www-form-urlencoded";

  /** Not all at once, because the machine refuses too many new connections. */
  private static final Executor CLIENTS =
      Executors.newFixedThreadPool(40, Thread.ofVirtual().factory());

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final StubIdentityProvider LOGIN = new StubIdentityProvider();

  /** The levels of the store, with a role that gives each. */
  private enum Level {
    PUBLIC(null),
    INTERNAL("reader"),
    SECRET("inspector");

    private final String role;

    Level(String role) {
      this.role = role;
    }

    /** What only the data of this level and those above has. */
    String mark() {
      return "only-for-" + name().toLowerCase();
    }

    String account() {
      return name().toLowerCase();
    }

    /** The headers of a caller at this level, followed by others. */
    String[] headers(String... others) {
      List<String> all = new ArrayList<>(List.of(others));
      if (role != null) {
        all.addAll(List.of("Authorization", "Bearer " + LOGIN.token("caller-" + role, role)));
      }
      return all.toArray(String[]::new);
    }
  }

  static {
    for (Level account : Level.values()) {
      Model data = STORE.data(account.account());
      for (Level level : Level.values()) {
        if (level.ordinal() <= account.ordinal()) {
          add(data, level);
        }
      }
    }
    add(STORE.data(), Level.PUBLIC);
  }

  private static void add(Model data, Level level) {
    Resource thing = data.createResource(BASE + "/id/installatie/1");
    data.add(thing, RDFS.label, "Installatie");
    data.add(thing, data.createProperty(NS + "nota"), level.mark());
    // Everybody sees this property, but its name is only known at the level itself
    String property = NS + "eigenschap-" + level.ordinal();
    data.add(data.createResource(property), RDFS.label, "naam-" + level.mark());
    for (Level any : Level.values()) {
      data.add(thing, data.createProperty(NS + "eigenschap-" + any.ordinal()), "x");
    }
    data.add(data.createResource("urn:release"), RDFS.comment, "1");
    for (int i = 1; i <= 3; i++) {
      data.add(
          thing,
          data.createProperty(NS + "deel"),
          data.createResource(BASE + "/id/deel/" + level.mark() + "-" + i));
    }
    data.add(data.createResource(BASE + "/ns/v"), RDFS.label, "Woorden");
    data.add(data.createResource(BASE + "/ns/v#" + level.mark()), RDF.type, RDFS.Class);
    data.add(
        data.createResource(BASE + "/id/installatie/" + level.mark()), RDFS.label, level.mark());
    data.add(data.createResource(BASE + "/id/a%2Fb/c%25d"), RDFS.comment, level.mark());
  }

  @LocalServerPort private int port;
  @Autowired private MeterRegistry metrics;
  private Http http;

  @DynamicPropertySource
  static void addresses(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
    registry.add("idp.issuer", LOGIN::issuer);
    registry.add("idp.keys", LOGIN::keys);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
  }

  // Story 1

  @ParameterizedTest
  @ValueSource(strings = {"ttl", "nt", "rdf", "jsonld", "rj", "html"})
  @DisplayName("AC-1.1, AC-1.2 each caller gets the triples of their level, in every format")
  void describesPerLevel(String format) {
    for (Level level : Level.values()) {
      var response = http.get("/doc/installatie/1." + format, level.headers());

      assertThat(response.statusCode()).isEqualTo(200);
      assertHasDataOf(level, response);
    }
  }

  @Test
  @DisplayName("AC-1.3, AC-1.4, AC-1.5 the highest role counts, or the nearest level below it")
  void derivesLevel() {
    assertHasDataOf(Level.SECRET, as("/doc/installatie/1", "reader", "inspector", "officer"));
    assertHasDataOf(Level.PUBLIC, as("/doc/installatie/1"));
    assertHasDataOf(Level.PUBLIC, as("/doc/installatie/1", "unknown", "Reader", "internal"));
    // The store has no level for confidential
    assertHasDataOf(Level.INTERNAL, as("/doc/installatie/1", "officer"));
  }

  @Test
  @DisplayName("AC-1.5 what is the same as for the public is as public")
  void sharesPublicLevel() {
    var response = as("/doc/installatie/1", "unknown");

    assertThat(response.headers().firstValue("Cache-Control"))
        .isEqualTo(http.get("/doc/installatie/1").headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("public"));
    assertThat(header(response, "ETag")).isEqualTo(header(http.get("/doc/installatie/1"), "ETag"));
  }

  @Test
  @DisplayName("AC-1.6 a list has the members of the level, and the pages that these make")
  void pagesPerLevel() {
    String list = "/doc/installatie/1?_property=ex:deel&_page=";
    for (Level level : Level.values()) {
      int pages = ((level.ordinal() + 1) * 3 + 1) / 2;
      StringBuilder all = new StringBuilder();
      for (int page = 1; page <= pages; page++) {
        var response = http.get(list + page, level.headers());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(String.join(" ", response.headers().allValues("Link")).contains("rel=\"next\""))
            .isEqualTo(page < pages);
        all.append(response.body());
      }
      for (Level other : Level.values()) {
        assertThat(all.toString().contains("/deel/" + other.mark() + "-3"))
            .isEqualTo(other.ordinal() <= level.ordinal());
      }
      assertProblem(http.get(list + (pages + 1), level.headers()), 404, "not-found");
    }
  }

  @Test
  @DisplayName("AC-1.6, AC-3.8 a vocabulary has the terms, and a page the labels of the level")
  void showsTermsAndLabelsPerLevel() {
    for (Level level : Level.values()) {
      assertHasDataOf(level, http.get("/ns/v", level.headers()));
      assertHasDataOf(level, http.get("/ns/v.html", level.headers()));
      var page = http.get("/doc/installatie/1.html", level.headers());
      for (Level other : Level.values()) {
        assertThat(page.body().contains("naam-" + other.mark()))
            .isEqualTo(other.ordinal() <= level.ordinal());
      }
      assertHasDataOf(level, page);
    }
  }

  @Test
  @DisplayName("AC-1.7 a query runs with the account of the level, sent in each way")
  void queriesPerLevel() {
    String select = "SELECT ?o { ?s <" + NS + "nota> ?o }";
    for (Level level : Level.values()) {
      assertHasDataOf(level, query(select, level));
      assertHasDataOf(level, query("CONSTRUCT WHERE { ?s <" + NS + "nota> ?o }", level));
      assertHasDataOf(
          level, http.post("/sparql", "application/sparql-query", select, level.headers()));
    }
  }

  @Test
  @DisplayName("AC-1.8 the roles of one domain give nothing in another")
  void keepsDomainsApart() {
    assertHasDataOf(Level.INTERNAL, as("/other/doc/installatie/1", "clerk"));
    assertHasDataOf(Level.PUBLIC, as("/doc/installatie/1", "clerk"));
    assertHasDataOf(Level.PUBLIC, as("/other/doc/installatie/1", "reader", "inspector"));
  }

  @Test
  @DisplayName("AC-1.9 a browser asks for a page again after logging in or out, and gets the other")
  void showsPageAgain() {
    Level before = Level.PUBLIC;
    for (Level after : List.of(Level.INTERNAL, Level.SECRET, Level.PUBLIC)) {
      var old = http.get("/doc/installatie/1", before.headers("Accept", BROWSER));
      assertThat(header(old, "Cache-Control")).contains("max-age=0", "must-revalidate");

      String tag = header(old, "ETag");
      String[] again = {"Accept", BROWSER, "If-None-Match", tag};
      var other = http.get("/doc/installatie/1", after.headers(again));
      assertThat(other.statusCode()).isEqualTo(200);
      assertHasDataOf(after, other);
      assertThat(http.get("/doc/installatie/1", before.headers(again)).statusCode()).isEqualTo(304);
      before = after;
    }
  }

  @Test
  @DisplayName("AC-1.9 that there is no page is not remembered either")
  void asksAgainForMissingPage() {
    String path = "/doc/installatie/" + Level.INTERNAL.mark();

    var missing = http.browse(path);
    assertThat(missing.statusCode()).isEqualTo(404);
    assertThat(header(missing, "Cache-Control")).contains("max-age=0");
    assertThat(http.get(path, Level.INTERNAL.headers("Accept", BROWSER)).statusCode())
        .isEqualTo(200);
  }

  // Story 2

  static Stream<String> invalidTokens() {
    JWK unknown = StubIdentityProvider.key("first");
    return Stream.of(
        "",
        "damaged",
        LOGIN.token("jo", "reader") + "x",
        LOGIN.token(unknown, JWSAlgorithm.ES256, "JWT", claims -> {}),
        LOGIN.token(claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(90)))),
        LOGIN.token(claims -> claims.issuer("https://login.other.example")),
        LOGIN.token(claims -> claims.audience("other")));
  }

  @ParameterizedTest
  @MethodSource("invalidTokens")
  @DisplayName("AC-2.2 a token that is not valid gives 401, also for public data")
  void refusesInvalidToken(String token) {
    for (String path : List.of("/doc/installatie/1", "/id/installatie/1", "/sparql")) {
      var response = http.get(path, "Authorization", ("Bearer " + token).strip());

      assertProblem(response, 401, "invalid-token");
      assertThat(header(response, "WWW-Authenticate")).isEqualTo("Bearer error=\"invalid_token\"");
      assertThat(header(response, "Cache-Control")).isEqualTo("no-store");
      assertThat(response.headers().allValues("Vary")).contains("Authorization");
      assertThat(header(response, "Access-Control-Expose-Headers")).contains("WWW-Authenticate");
      if (!token.isEmpty()) {
        assertThat(response.body()).contains("The token is not valid.").doesNotContain(token);
      }
    }
    var page = http.get("/doc/installatie/1", "Accept", BROWSER, "Authorization", "Bearer x");
    assertThat(page.statusCode()).isEqualTo(401);
    assertThat(page.body()).contains("Uw aanmelding is niet geldig");
  }

  @Test
  @DisplayName("AC-2.2 a URL that is no endpoint gives its own error first")
  void findsEndpointFirst() {
    assertProblem(http.get("/nothing", "Authorization", "Bearer x"), 404, "not-found");
    assertProblem(http.get("/doc/a/b;c", "Authorization", "Bearer x"), 404, "not-found");
  }

  @Test
  @DisplayName("AC-2.3 a script of another site may send a token")
  void allowsTokenOfScript() {
    String[] preflight = {
      "Origin", "https://app.example.org",
      "Access-Control-Request-Method", "GET",
      "Access-Control-Request-Headers", "authorization"
    };

    var response = http.exchange("OPTIONS", HOST, "/doc/installatie/1", preflight);
    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(header(response, "Access-Control-Allow-Headers")).isEqualTo("*, Authorization");
    assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(header(as("/doc/installatie/1", "reader"), "Access-Control-Allow-Origin"))
        .isEqualTo("*");

    var open = http.exchange("OPTIONS", HOST, "/open/doc/installatie/1", preflight);
    assertThat(header(open, "Access-Control-Allow-Headers")).isEqualTo("*");
  }

  @Test
  @DisplayName("AC-2.4 a token in the query string or in a form is not used")
  void ignoresTokenElsewhere() {
    String token = LOGIN.token("jo", "inspector");
    String query =
        "query=SELECT%20%3Fo%20%7B%20%3Fs%20%3Chttps%3A%2F%2Fexample.org%2Fns%2Fnota%3E%20%3Fo%20%7D";

    assertHasDataOf(Level.PUBLIC, http.get("/doc/installatie/1?access_token=" + token));
    assertHasDataOf(
        Level.PUBLIC,
        http.get("/sparql?" + query + "&access_token=" + token, "Accept", "text/csv"));
    assertHasDataOf(
        Level.PUBLIC,
        http.post("/sparql", FORM, query + "&access_token=" + token, "Accept", "text/csv"));
    assertHasDataOf(
        Level.PUBLIC,
        http.get(
            "/doc/installatie/1",
            "X-Forwarded-User",
            "jo",
            "X-Roles",
            "inspector",
            "Cookie",
            "token=" + token));
  }

  @Test
  @DisplayName("AC-2.5, FR-4 who has a valid token has a limit of their own")
  void countsCallersApart() {
    String path = "/limited/doc/installatie/1";
    String[] first = {"Authorization", "Bearer " + LOGIN.token("first", "reader")};
    String[] again = {"Authorization", "Bearer " + LOGIN.token("first")};
    String[] second = {"Authorization", "Bearer " + LOGIN.token("second", "reader")};
    for (int i = 0; i < 3; i++) {
      assertThat(http.get(path, first).statusCode()).isEqualTo(200);
    }

    assertProblem(http.get(path, first), 429, "rate-limited");
    // Another token of the same caller
    assertProblem(http.get(path, again), 429, "rate-limited");
    assertThat(http.get(path, second).statusCode()).isEqualTo(200);

    // Both the refused ones and the anonymous ones count for the address
    for (int i = 0; i < 2; i++) {
      assertProblem(http.get(path, "Authorization", "Bearer x"), 401, "invalid-token");
    }
    assertThat(http.get(path).statusCode()).isEqualTo(200);
    assertProblem(http.get(path), 429, "rate-limited");
    assertProblem(http.get(path, "Authorization", "Bearer x"), 429, "rate-limited");
    assertThat(http.get(path, second).statusCode()).isEqualTo(200);
  }

  // Story 3

  @Test
  @DisplayName("AC-3.1 callers of all levels at the same time each get their own data")
  void keepsLevelsApartAtTheSameTime() {
    Random random = new Random(11);
    List<String> paths =
        List.of(
            "/doc/installatie/1",
            "/doc/installatie/1.html",
            "/doc/installatie/1.jsonld",
            "/doc/installatie/1?_property=ex:deel&_page=1",
            "/ns/v",
            "/app/1");
    List<CompletableFuture<Void>> requests = new ArrayList<>();
    for (int i = 0; i < 600; i++) {
      Level level = Level.values()[random.nextInt(3)];
      String path = paths.get(random.nextInt(paths.size()));
      boolean list = path.contains("?");
      requests.add(
          CompletableFuture.runAsync(
              () -> {
                var response = http.get(path, level.headers());
                assertThat(response.statusCode()).isEqualTo(200);
                if (list) {
                  assertHasNothingAbove(level, response);
                } else {
                  assertHasDataOf(level, response);
                }
              },
              CLIENTS));
    }
    requests.forEach(CompletableFuture::join);
  }

  @Test
  @DisplayName("AC-3.2 the tag of one level is not that of another, in any format")
  void hasTagPerLevel() {
    // With a version of the data, only the level tells two descriptions apart
    for (String path :
        List.of(
            "/versioned/doc/installatie/1.ttl",
            "/versioned/doc/installatie/1.html",
            "/versioned/ns/v.nt",
            "/doc/installatie/1.ttl",
            "/versioned/doc/installatie/1?_property=ex:deel&_page=1")) {
      for (Level level : Level.values()) {
        String tag = header(http.get(path, level.headers()), "ETag");
        for (Level other : Level.values()) {
          assertThat(http.get(path, other.headers("If-None-Match", tag)).statusCode())
              .as("%s from %s to %s", path, level, other)
              .isEqualTo(level == other ? 304 : 200);
        }
      }
    }
  }

  /**
   * A request for every kind of answer, with the status and whether its level can be above public.
   */
  static Stream<Arguments> everyKindOfAnswer() {
    return Stream.of(
        answer("GET", "/doc/installatie/1", 200, true),
        answer("HEAD", "/doc/installatie/1", 200, true),
        answer("GET", "/doc/installatie/1.jsonld", 200, true),
        answer("GET", "/doc/installatie/1", 200, true, "Accept", BROWSER),
        answer("GET", "/doc/installatie/1", 304, true, "If-None-Match", "*"),
        answer("GET", "/doc/installatie/1", 304, true, "If-None-Match", "*", "Accept", BROWSER),
        answer("GET", "/doc/installatie/1?_property=ex:deel&_page=1", 200, true),
        answer("GET", "/doc/installatie/1.html?_property=ex:deel&_page=1", 200, true),
        answer("GET", "/ns/v", 200, true),
        answer("GET", "/app/1", 200, true),
        answer("GET", "/app/1", 303, true, "Accept", BROWSER),
        answer("GET", "/sparql", 200, true),
        answer("GET", "/sparql?query=ASK%7B%7D", 200, true, "Accept", "text/csv, */*"),
        answer("GET", "/sparql?query=CONSTRUCT%20WHERE%7B%3Fs%20%3Fp%20%3Fo%7D", 200, true),
        answer("GET", "/sparql?query=nonsense", 400, true),
        answer("GET", "/sparql?query=ASK%7B%7D", 406, true, "Accept", "image/png"),
        answer("POST", "/sparql", 415, true, "Content-Type", "image/png"),
        answer("PUT", "/sparql", 405, true),
        answer("GET", "/doc/installatie/999", 404, true),
        answer("GET", "/doc/installatie/999", 404, true, "Accept", BROWSER),
        answer("GET", "/doc/installatie/1?_page=x", 400, true),
        answer("GET", "/doc/installatie/1.ttl?_format=nt", 400, true),
        answer("GET", "/doc/installatie/1", 406, true, "Accept", "image/png"),
        answer("POST", "/doc/installatie/1", 405, true),
        answer("GET", "/failing/1", 502, true),
        answer("GET", "/failing/1", 502, true, "Accept", BROWSER),
        answer("GET", "/silent/1", 504, true),
        // The same for everybody
        answer("GET", "/id/installatie/1", 303, false),
        answer("POST", "/id/installatie/1", 405, false),
        answer("GET", "/context/v1.0.jsonld", 200, false),
        answer("GET", "/context/v9.9.jsonld", 404, false),
        answer("GET", "/nothing", 404, false),
        answer("GET", "/nothing", 404, false, "Accept", BROWSER),
        answer("GET", "/error", 404, false));
  }

  private static Arguments answer(
      String method, String path, int status, boolean hasLevel, String... headers) {
    return Arguments.of(method, path, status, hasLevel, headers);
  }

  @ParameterizedTest
  @MethodSource("everyKindOfAnswer")
  @DisplayName("AC-3.3, AC-3.4, AC-3.8 every answer says for whom it is")
  void saysForWhomItIs(String method, String path, int status, boolean hasLevel, String[] headers) {
    for (Level level : Level.values()) {
      var response = http.send(method, HOST, path, level.headers(headers));
      String cache = String.valueOf(header(response, "Cache-Control"));

      assertThat(response.statusCode()).isEqualTo(status);
      assertThat(response.headers().allValues("Cache-Control")).hasSizeLessThan(2);
      assertThat(varyOf(response)).contains("Authorization").doesNotHaveDuplicates();
      assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
      assertHasNothingAbove(level, response);
      boolean isPage = Arrays.asList(headers).contains(BROWSER) || path.contains(".html");
      if (isPage && status != 303 && cache.contains("max-age")) {
        assertThat(cache).contains("max-age=0");
      }
      if (hasLevel && level != Level.PUBLIC) {
        assertThat(cache).containsAnyOf("private", "no-store").doesNotContain("public");
        assertThat(header(response, "X-Robots-Tag")).isEqualTo("noindex");
      } else {
        assertThat(cache).doesNotContain("private");
        assertThat(header(response, "X-Robots-Tag")).isNull();
      }
    }
  }

  @Test
  @DisplayName("AC-3.4 what Tomcat refuses itself depends on the caller as well")
  void saysSoForWhatTomcatRefuses() throws Exception {
    assertThat(http.raw("/doc/installatie/%zz")).startsWith("HTTP/1.1 400").contains("Vary: Auth");
    assertThat(http.raw("/open/doc/installatie/%zz")).doesNotContain("Authorization");
  }

  @Test
  @DisplayName("AC-3.5 what a caller may not see is as what does not exist")
  void hidesThatThereIsMore() {
    for (String accept : List.of("text/turtle", BROWSER)) {
      for (Level level : List.of(Level.PUBLIC, Level.INTERNAL)) {
        String hidden = "/doc/installatie/" + Level.SECRET.mark();
        var response = http.get(hidden, level.headers("Accept", accept));
        var nothing = http.get("/doc/installatie/999", level.headers("Accept", accept));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(comparable(response)).isEqualTo(comparable(nothing));
        assertThat(header(response, "WWW-Authenticate")).isNull();
      }
    }
    assertThat(
            http.get("/doc/installatie/" + Level.SECRET.mark(), Level.SECRET.headers())
                .statusCode())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("AC-3.7 the log and the metrics hold a hash, and nothing else of the caller")
  void logsNoIdentity(CapturedOutput output) {
    String token = LOGIN.token("jo.example@example.org", "reader", "role-of-jo");
    String[] headers = {"Authorization", "Bearer " + token};
    for (String path : List.of("/doc/installatie/1", "/failing/1", "/silent/1", "/sparql")) {
      http.get(path, headers);
    }
    String expired =
        LOGIN.token(claims -> claims.subject("jo.example@example.org").expirationTime(new Date(0)));
    http.get("/doc/installatie/1", "Authorization", "Bearer " + expired);

    assertThat(output.getAll())
        .contains("\"access_level\":\"internal\"")
        .containsPattern("\"hash\":\"[0-9a-f]{64}\"")
        .contains("It has expired.")
        .doesNotContain(
            "jo.example", "role-of-jo", token.split("\\.")[1], token.split("\\.")[2], expired);
    assertThat(
            metrics.getMeters().toString()
                + metrics.getMeters().stream().map(m -> m.getId()).toList())
        .doesNotContain("jo.example");
  }

  // Story 4

  @Test
  @DisplayName("AC-4.1 in a domain without access, the Authorization header changes nothing")
  void ignoresHeaderWithoutAccess() {
    List<String> sent = new ArrayList<>(invalidTokens().map(t -> ("Bearer " + t).strip()).toList());
    sent.add("Bearer " + LOGIN.token("jo", "reader", "inspector", "clerk"));
    sent.add("Basic am86c2VjcmV0");
    for (String path :
        List.of(
            "/doc/installatie/1",
            "/doc/installatie/1.html",
            "/id/installatie/1",
            "/sparql",
            "/doc/a/b")) {
      var without = http.get("/open" + path);
      assertThat(varyOf(without)).doesNotContain("Authorization");
      assertThat(header(without, "Access-Control-Expose-Headers"))
          .isEqualTo("Link, Location, Content-Location, ETag, Retry-After");
      for (String header : sent) {
        var with = http.get("/open" + path, "Authorization", header);
        assertThat(with.statusCode()).isEqualTo(without.statusCode());
        assertThat(comparable(with)).isEqualTo(comparable(without));
      }
    }
  }

  @Test
  @DisplayName("AC-4.3 a level can have a store of its own")
  void readsLevelFromOtherStore() {
    assertHasDataOf(Level.PUBLIC, http.get("/other-store/1"));
    assertHasDataOf(Level.INTERNAL, as("/other-store/1", "reader"));
    // It has no level above that
    assertHasDataOf(Level.INTERNAL, as("/other-store/1", "inspector"));
  }

  @Test
  @DisplayName(
      "AC-3.1 a store that refuses the account of a level gives an error, and no less data")
  void doesNotFallBack() {
    assertHasDataOf(Level.PUBLIC, http.get("/refusing/1"));
    var response = as("/refusing/1", "reader");
    assertProblem(response, 502, "source-error");
    assertThat(response.body()).doesNotContain(Level.PUBLIC.mark(), StubSparqlEndpoint.SECRET);
  }

  // Story 5

  @ParameterizedTest
  @EnumSource(Level.class)
  @DisplayName("AC-5.5 a URL with an encoded slash or percent sign works, without a cookie")
  void readsEncodedPaths(Level level) {
    var response = http.get("/doc/a%2Fb/c%25d", level.headers());

    assertThat(response.statusCode()).isEqualTo(200);
    assertHasDataOf(level, response);
    assertThat(header(response, "Set-Cookie")).isNull();
  }

  private HttpResponse<String> as(String path, String... roles) {
    return http.get(path, "Authorization", "Bearer " + LOGIN.token("somebody", roles));
  }

  private HttpResponse<String> query(String query, Level level) {
    return http.post(
        "/sparql",
        FORM,
        "query=" + java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8),
        level.headers());
  }

  private static List<String> varyOf(HttpResponse<?> response) {
    return response.headers().allValues("Vary").stream()
        .flatMap(value -> Stream.of(value.split("\\s*,\\s*")))
        .toList();
  }

  private static void assertHasDataOf(Level level, HttpResponse<String> response) {
    assertThat(response.body()).contains(level.mark());
    assertHasNothingAbove(level, response);
  }

  private static void assertHasNothingAbove(Level level, HttpResponse<String> response) {
    for (Level other : Level.values()) {
      if (other.ordinal() > level.ordinal()) {
        assertThat(response.body()).doesNotContain(other.mark());
        assertThat(response.headers().map().toString()).doesNotContain(other.mark());
      }
    }
  }

  /** The headers and the body, without what differs for every request or from URL to URL. */
  private static Map<String, Object> comparable(HttpResponse<String> response) {
    Map<String, Object> all = new TreeMap<>(response.headers().map());
    all.remove("date");
    all.remove("connection"); // Tomcat closes one after a hundred requests
    all.put("body", response.body().replaceAll("urn:uuid:[0-9a-f-]+", ""));
    return all;
  }
}
