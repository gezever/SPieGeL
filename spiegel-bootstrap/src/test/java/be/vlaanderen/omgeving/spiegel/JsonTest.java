package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.JsonLdOptions;
import com.apicatalog.jsonld.http.HttpResponse;
import com.apicatalog.jsonld.loader.HttpLoader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.json.JSONException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 5 of feature 003: ask for JSON; and AC-6.2, that a domain without a context has none. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:json-ld.yml")
class JsonTest {

  private static final String BASE = "https://data.example.org";
  private static final String PATH = "/doc/bedrijf/42";
  private static final String CONTEXT = BASE + "/context/v1.0.jsonld";
  private static final String CONTEXT_LINK =
      "<"
          + CONTEXT
          + ">; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"";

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

  @ParameterizedTest
  @CsvSource({
    PATH + ", application/json, true",
    PATH + ", 'image/png, application/json;q=0.9, text/turtle;q=0.5', true",
    PATH + ".json, text/turtle, false",
    PATH + "?_format=json, text/turtle, false",
    PATH + ".json?_format=json, text/turtle, false"
  })
  @DisplayName("AC-5.1, AC-5.3, AC-5.5 JSON is the document of JSON-LD, with the context in a link")
  void describesInJson(String path, String accept, boolean negotiated) throws JSONException {
    var response = http.get(path, "Accept", accept);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "Content-Type")).isEqualTo("application/json");
    assertThat(header(response, "Vary")).isEqualTo(negotiated ? "Accept" : null);
    assertThat(header(response, "Content-Location"))
        .isEqualTo(negotiated ? BASE + PATH + ".json" : null);
    assertThat(header(response, "Content-Disposition")).isEqualTo("inline; filename=\"42.json\"");
    assertThat(response.headers().allValues("Link")).contains(CONTEXT_LINK);
    assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(header(response, "Access-Control-Expose-Headers").split(", ")).contains("Link");
    String jsonLd = http.get(PATH + ".jsonld").body();
    assertThat(jsonLd).startsWith("{\"@context\":\"" + CONTEXT + "\",");
    JSONAssert.assertEquals(
        jsonLd.replace("\"@context\":\"" + CONTEXT + "\",", ""),
        response.body(),
        JSONCompareMode.NON_EXTENSIBLE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        PATH,
        "/doc/vorm/lijst",
        "/doc/vorm/gedeeld",
        "/doc/vorm/kring",
        "/doc/vorm/vergeten",
        "/doc/vorm/tekst"
      })
  @DisplayName("AC-5.2 a standard processor that follows the link reads the triples of Turtle")
  void hasSameTriples(String path) throws JsonLdError {
    JsonLdOptions options = new JsonLdOptions(new HttpLoader(this::fetch));
    String expanded = JsonLd.expand(URI.create(BASE + path + ".json")).options(options).get() + "";

    Graph expected = read(http.get(path + ".ttl").body(), Lang.TURTLE);
    assertThat(expected.isEmpty()).isFalse();
    assertThat(read(expanded, Lang.JSONLD).isIsomorphicWith(expected)).as(expanded).isTrue();
  }

  @Test
  @DisplayName("AC-3.6 a prefix that is switched off is so in the document itself")
  void switchesPrefixOff() {
    assertThat(http.get("/doc/vorm/vergeten.json").body())
        .startsWith("{\"@context\":{\"ex\":null},\"@graph\":[");
  }

  @ParameterizedTest
  @ValueSource(strings = {"ttl", "jsonld", "json", "nt", "rdf", "rj"})
  @DisplayName("AC-5.3 every format links to all, and only JSON to the context")
  void linksToJson(String extension) {
    List<String> links = new ArrayList<>();
    links.add(alternate("html", "text/html"));
    links.add(alternate("ttl", "text/turtle"));
    links.add(alternate("jsonld", "application/ld+json"));
    links.add(alternate("json", "application/json"));
    links.add(alternate("nt", "application/n-triples"));
    links.add(alternate("rdf", "application/rdf+xml"));
    links.add(alternate("rj", "application/rdf+json"));
    if (extension.equals("json")) {
      links.add(CONTEXT_LINK);
    }

    assertThat(http.get(PATH + "." + extension).headers().allValues("Link"))
        .containsExactlyElementsOf(links);
  }

  @ParameterizedTest
  @CsvSource({PATH + ", application/json", PATH + ".json, text/turtle"})
  @DisplayName("AC-5.3 JSON has a tag of its own, which gives 304; HEAD has the headers of GET")
  void hasEntityTag(String path, String accept) {
    var full = http.get(path, "Accept", accept);
    String tag = header(full, "ETag");
    assertThat(tag).isNotEqualTo(header(http.get(PATH + ".jsonld"), "ETag"));

    assertThat(http.get(PATH + ".jsonld", "If-None-Match", tag).statusCode()).isEqualTo(200);
    for (String method : List.of("GET", "HEAD")) {
      var known = http.send(method, HOST, path, "Accept", accept, "If-None-Match", tag);
      assertThat(known.statusCode()).isEqualTo(304);
      assertThat(known.body()).isEmpty();
      assertSameHeaders(known, full);
    }
    var head = http.send("HEAD", HOST, path, "Accept", accept);
    assertThat(head.statusCode()).isEqualTo(200);
    assertThat(head.body()).isEmpty();
    assertSameHeaders(head, full);
    assertThat(header(head, "Content-Length")).isEqualTo(header(full, "Content-Length"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          application/json, application/ld+json       | application/ld+json
          application/n-triples, application/json     | application/json
          application/json, text/turtle               | text/turtle
          application/json, application/ld+json;q=0.9 | application/json
          application/*                               | application/ld+json
          application/*+json, application/json;q=0.5  | application/ld+json
          application/*, text/html;q=0.5              | application/ld+json
          */*                                         | text/html;charset=UTF-8
          """)
  @DisplayName("AC-5.4 between equals, JSON comes after JSON-LD and before N-Triples")
  void hasPlaceInOrder(String accept, String mediaType) {
    assertThat(header(http.get(PATH, "Accept", accept), "Content-Type")).isEqualTo(mediaType);
  }

  @Test
  @DisplayName("An unknown _format gives the formats of the domain; what JSON cannot express, 406")
  void namesFormats() {
    var unknown = http.get(PATH + "?_format=xyz");
    assertProblem(unknown, 406, "not-acceptable");
    assertThat(unknown.body())
        .contains("The value of _format is not one of html, ttl, jsonld, json, nt, rdf and rj.");
    assertProblem(http.get(PATH + ".json?_format=jsonld"), 400, "invalid-request");

    var impossible = http.get("/doc/vorm/uitspraak.json");
    assertProblem(impossible, 406, "not-acceptable");
    assertThat(impossible.body()).contains("The description cannot be expressed in JSON.");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          /plain/doc/bedrijf/42                   | None of the media types in Accept is available.
          /plain/doc/bedrijf/42.json              | The descriptions of this domain are not available in JSON.
          /plain/doc/bedrijf/42.json?_format=json | The descriptions of this domain are not available in JSON.
          /plain/doc/bedrijf/42?_format=json      | The value of _format is not one of html, ttl, jsonld, nt, rdf and rj.
          """)
  @DisplayName("AC-6.2 a domain without a context has no JSON, and answers 406 without a query")
  void refusesJsonWithoutContext(String path, String detail) {
    var response = http.get(path, "Accept", "application/json");

    assertProblem(response, 406, "not-acceptable");
    assertThat(response.body()).contains("\"detail\":\"" + detail + "\"");
    assertThat(header(response, "Vary"))
        .isEqualTo(path.equals("/plain/doc/bedrijf/42") ? "Accept" : null);
    assertThat(STORE.requestCount()).isZero();
  }

  @Test
  @DisplayName("AC-6.2 no link of a domain without a context names JSON or a context")
  void linksToNoJsonWithoutContext() {
    assertThat(http.get("/plain/doc/bedrijf/42.jsonld").headers().allValues("Link"))
        .hasSize(6)
        .noneMatch(link -> link.contains(".json>") || link.contains("#context"));
  }

  private static String alternate(String extension, String mediaType) {
    return "<%s%s.%s>; rel=\"alternate\"; type=\"%s\"".formatted(BASE, PATH, extension, mediaType);
  }

  private static void assertSameHeaders(
      java.net.http.HttpResponse<?> response, java.net.http.HttpResponse<?> full) {
    for (String name : List.of("ETag", "Cache-Control", "Vary", "Content-Location", "Link")) {
      assertThat(response.headers().allValues(name))
          .as(name)
          .isEqualTo(full.headers().allValues(name));
    }
  }

  /** Lets the processor of Titanium find the public address of the domain at the local port. */
  private HttpResponse fetch(URI uri, String accept) {
    assertThat(uri.toString()).startsWith(BASE + "/");
    var response = http.get(uri.getRawPath(), "Accept", accept);
    return new HttpResponse() {
      @Override
      public int statusCode() {
        return response.statusCode();
      }

      @Override
      public InputStream body() {
        return new ByteArrayInputStream(response.body().getBytes(StandardCharsets.UTF_8));
      }

      @Override
      public Collection<String> links() {
        return response.headers().allValues("Link");
      }

      @Override
      public Optional<String> contentType() {
        return Optional.ofNullable(header(response, "Content-Type"));
      }

      @Override
      public Optional<String> location() {
        return Optional.empty();
      }

      @Override
      public void close() {}
    };
  }

  private static Graph read(String text, Lang lang) {
    Graph graph = GraphFactory.createDefaultGraph();
    RDFParser.fromString(text, lang)
        .errorHandler(ErrorHandlerFactory.errorHandlerNoLogging)
        .parse(graph);
    return graph;
  }
}
