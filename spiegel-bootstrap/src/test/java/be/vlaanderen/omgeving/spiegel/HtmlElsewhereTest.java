package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.BROWSER;
import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.vocabulary.RDFS;
import org.jsoup.Jsoup;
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

/** Feature 009: people go to another application, and programs get their data. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:html-elsewhere.yml")
class HtmlElsewhereTest {

  private static final String PRODUCT = "/doc/product/5";
  private static final String ELSEWHERE = "https://products.example.org/product/5";

  /** What the clients of the trial sent, as it was logged. */
  private static final String CHROMIUM =
      "text/html,application/xhtml+xml,application/xml;q=0.9,image/jxl,image/avif,image/webp,"
          + "image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7";

  private static final String COMUNICA =
      "application/n-quads,application/trig;q=0.95,application/ld+json;q=0.9,"
          + "application/n-triples;q=0.8,text/turtle;q=0.6,application/rdf+xml;q=0.5,"
          + "text/n3;q=0.35,application/xml;q=0.3,image/svg+xml;q=0.3,text/xml;q=0.3,"
          + "text/html;q=0.2,application/xhtml+xml;q=0.18,application/json;q=0.135,"
          + "text/shaclc;q=0.1,text/shaclc-ext;q=0.05";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Model data = STORE.data();
    String id = "https://data.example.org/id/";
    data.createResource(id + "product/5").addProperty(RDFS.label, "Vergunning", "nl");
    var withList = data.createResource(id + "product/7");
    for (int i = 1; i <= 5; i++) {
      withList.addProperty(
          data.createProperty("https://example.org/ns/deel"),
          data.createResource(id + "deel/" + i));
    }
    data.createResource(id + "organisatie/5").addProperty(RDFS.label, "Organisatie", "nl");
    // RDF/XML has no name for this property
    data.createResource(id + "product/6")
        .addProperty(data.createProperty("https://example.org/ns/1"), "x");
  }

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
  @ValueSource(
      strings = {
        BROWSER,
        CHROMIUM,
        "text/html",
        "text/turtle;q=0.9, text/html",
        "text/turtle, text/html",
        "*/*, text/html",
        "text/html;q=0.5, text/turtle;q=0.4"
      })
  @DisplayName("AC-1.1, AC-1.4, AC-2.4, AC-5.6 who prefers HTML is sent on, without a query")
  void redirectsPeople(String accept) {
    var response = http.get(PRODUCT, "Accept", accept);

    assertRedirect(response, ELSEWHERE);
    assertThat(response.body()).isEmpty();
    assertThat(response.headers().allValues("Vary")).contains("Accept");
    assertThat(header(response, "Cache-Control")).isEqualTo("max-age=300, public");
    assertThat(response.headers().map()).doesNotContainKeys("etag", "content-location", "link");
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.2 the id URI answers as before, and leads there through the document")
  void followsIdentifier() {
    var identifier = http.browse("/id/product/5");

    assertRedirect(identifier, "https://data.example.org/doc/product/5");
    assertRedirect(http.browse(PRODUCT), ELSEWHERE);
    assertThat(headers(identifier)).isEqualTo(headers(http.browse("/plain/id/product/5")));
  }

  @Test
  @DisplayName("AC-1.3 HEAD gives the same status and headers as GET")
  void answersHead() {
    var head = http.send("HEAD", HOST, PRODUCT, "Accept", BROWSER);

    assertThat(head.statusCode()).isEqualTo(303);
    var get = headers(http.browse(PRODUCT));
    get.remove("content-length");
    assertThat(headers(head)).isEqualTo(get);
  }

  @Test
  @DisplayName("AC-1.4 people are sent on while the data source cannot be reached")
  void needsNoDataSource() {
    assertRedirect(http.browse("/down/5"), ELSEWHERE);
    assertProblem(http.get("/down/5"), 502, "source-error");
  }

  @Test
  @DisplayName("AC-1.5, AC-4.4 other endpoints of the domain keep their page")
  void leavesOtherEndpoints() {
    var response = http.browse("/doc/organisatie/5");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(Jsoup.parse(response.body()).select("h1").text()).isEqualTo("Organisatie");
    // Also for a client that accepts everything
    assertThat(header(http.get("/doc/organisatie/5", "Accept", "*/*"), "Content-Type"))
        .startsWith("text/html");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "text/turtle | text/turtle",
        COMUNICA + " | application/ld+json",
        "text/html;q=0.2, application/n-triples | application/n-triples",
        "*/* | text/turtle",
        "text/* | text/turtle",
        "application/* | application/ld+json",
        "text/html;q=0, */* | text/turtle",
        "text/html;q=0.1, */*;q=0.8 | text/turtle",
        "application/xhtml+xml, */*;q=0.1 | text/turtle",
      })
  @DisplayName("AC-2.1 to AC-2.3, AC-3.2 who prefers data gets it, as without a location")
  void givesData(String accept, String type) {
    var response = http.get(PRODUCT, "Accept", accept);
    var plain = http.get("/plain" + PRODUCT, "Accept", type);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "Content-Type")).startsWith(type);
    assertThat(response.headers().allValues("Vary")).contains("Accept");
    assertThat(headers(response)).isEqualTo(headers(plain));
    assertThat(response.body()).isEqualTo(plain.body());
    assertThat(response.headers().allValues("Link"))
        .contains(
            "<https://data.example.org/doc/product/5.html>; rel=\"alternate\"; type=\"text/html\"");
  }

  @Test
  @DisplayName("AC-2.3 a client without Accept gets Turtle, as Python's urllib does")
  void givesTurtleWithoutAccept() {
    var response = http.exchange("GET", HOST, PRODUCT);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "Content-Type")).startsWith("text/turtle");
  }

  @ParameterizedTest
  @ValueSource(strings = {".ttl", ".jsonld", ".nt", ".rdf", ".rj"})
  @DisplayName("AC-2.5 a format in the URL is what everyone gets")
  void givesFormatOfUrl(String suffix) {
    for (String path : List.of(suffix, "?_format=" + suffix.substring(1))) {
      var response = http.browse(PRODUCT + path);
      var plain = http.browse("/plain" + PRODUCT + path);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(headers(response)).isEqualTo(headers(plain));
      assertThat(response.body()).isEqualTo(plain.body());
    }
  }

  @Test
  @DisplayName("AC-2.1 a client that knows the data gets 304, and a browser is sent on")
  void looksAtTagOfDataOnly() {
    String tag = header(http.get(PRODUCT), "ETag");
    var known = http.get(PRODUCT, "If-None-Match", tag);
    var plain = http.get("/plain" + PRODUCT, "If-None-Match", "*");

    assertThat(known.statusCode()).isEqualTo(304);
    assertThat(headers(known)).isEqualTo(headers(plain));
    assertRedirect(http.get(PRODUCT, "Accept", BROWSER, "If-None-Match", tag), ELSEWHERE);
    assertRedirect(http.get(PRODUCT, "Accept", BROWSER, "If-None-Match", "*"), ELSEWHERE);
  }

  @ParameterizedTest
  @ValueSource(strings = {".html", "?_format=html"})
  @DisplayName("AC-3.1, AC-3.4 the URL of the HTML gives SPieGeL's own page, whatever Accept is")
  void givesOwnPage(String suffix) {
    for (String accept : List.of(BROWSER, "text/turtle", "*/*")) {
      var response = http.get(PRODUCT + suffix, "Accept", accept);

      assertThat(response.statusCode()).isEqualTo(200);
      var page = Jsoup.parse(response.body());
      assertThat(page.select("h1").text()).isEqualTo("Vergunning");
      assertThat(page.select("link[rel=canonical]").attr("href"))
          .isEqualTo("https://data.example.org/doc/product/5");
      assertThat(response.body())
          .isEqualTo(http.get("/plain" + PRODUCT + suffix, "Accept", accept).body());
    }
  }

  @Test
  @DisplayName("AC-3.3 a page of a list is SPieGeL's, and a client that accepts all gets Turtle")
  void givesOwnPagesOfLists() {
    String list = "/doc/product/7?_property=ex:deel";
    var page = http.browse(list);

    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(header(page, "Content-Type")).startsWith("text/html");
    // The same page, except that the way back is to SPieGeL's own page of the resource
    String back = "https://data.example.org/doc/product/7";
    assertThat(Jsoup.parse(page.body()).select("h1 a, h1 + * a").eachAttr("href"))
        .contains(back + ".html");
    assertThat(page.body())
        .isEqualTo(
            http.browse("/plain" + list)
                .body()
                .replace("\"" + back + "\"", "\"" + back + ".html\""));
    assertThat(header(http.get(list, "Accept", "*/*"), "Content-Type")).startsWith("text/turtle");
  }

  @Test
  @DisplayName("FR-1 HTML in the place of RDF/XML that cannot be written is also elsewhere")
  void redirectsForSecondChoice() {
    String accept = "application/rdf+xml, text/html;q=0.5";

    assertRedirect(
        http.get("/doc/product/6", "Accept", accept), "https://products.example.org/product/6");
    assertThat(http.get(PRODUCT, "Accept", accept).statusCode()).isEqualTo(200);
  }

  @ParameterizedTest
  @CsvSource({
    "/doc/product/a%20b, https://products.example.org/product/a%20b",
    "/doc/product/a.b, https://products.example.org/product/a.b",
    "/viewer/product/a%20b, https://viewer.example.org/?uri=https%3A%2F%2Fdata.example.org%2Fid%2Fproduct%2Fa%2520b&view=full#top",
    "/beside/5, https://data.example.org/app/product/5",
    "/hosted/viewer-2/5, https://viewer-2.apps.example.org/5",
    // AC-5.3
    "/found/5&view=none, https://search.example.org/find?id=5%26view%3Dnone",
    "/found/a+b, https://search.example.org/find?id=a%2Bb",
    "/found/a%23b%26c, https://search.example.org/find?id=a%23b%26c",
    // AC-5.4
    "/doc/product/5?x=1, https://products.example.org/product/5",
    "/found/5?id=6&x=1, https://search.example.org/find?id=5",
  })
  @DisplayName("AC-4.1 to AC-4.3, AC-4.8, AC-5.1, AC-5.3, AC-5.4 the location is filled in")
  void fillsInLocation(String path, String location) {
    assertRedirect(http.browse(path), location);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/doc/product/%2e%2e",
        "/doc/product/..%2fadmin",
        "/doc/product/a%5C..",
        "/viewer/a/%2E%2E/b",
        "/found/%2e",
        "/beside/%2e%2e",
        "/hosted/evil.example%2F/5",
        "/hosted/evil.example/5",
        "/hosted/viewer/%2e%2e",
      })
  @DisplayName("AC-5.2, AC-5.7 a value that could lead elsewhere gives 404")
  void refusesValues(String path) {
    var response = http.browse(path);

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(header(response, "Location")).isNull();
    assertThat(String.join(",", response.headers().allValues("Vary"))).contains("Accept");
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-5.3 a location that does not fit in the headers gives 400, and no error 500")
  void refusesLongLocation() {
    // Every comma takes three characters in a query
    assertThat(http.browse("/found/" + ",".repeat(2_000)).statusCode()).isEqualTo(303);
    for (int commas : List.of(2_400, 2_600, 3_000, 7_000)) {
      var response = http.browse("/found/" + ",".repeat(commas));

      assertThat(response.statusCode()).as("%d commas", commas).isEqualTo(400);
      assertThat(header(response, "Content-Type")).startsWith("text/html");
      assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
      assertThat(header(response, "Vary")).contains("Accept");
    }
  }

  @Test
  @DisplayName("FR-1 a request that is wrong gives an error and no redirect")
  void refusesWrongRequests() {
    assertThat(http.browse(PRODUCT + "?_page=2").statusCode()).isEqualTo(400);
    assertThat(http.browse(PRODUCT + ".ttl?_format=nt").statusCode()).isEqualTo(400);
    assertThat(http.browse(PRODUCT + "?_format=nonsense").statusCode()).isEqualTo(406);
    assertThat(http.get(PRODUCT, "Accept", "image/png").statusCode()).isEqualTo(406);
    assertThat(http.send("DELETE", HOST, PRODUCT, "Accept", BROWSER).statusCode()).isEqualTo(405);
  }

  @Test
  @DisplayName("AC-5.5 a redirect counts for the limit on descriptions")
  void hasLimit() {
    String path = "/limited" + PRODUCT;
    assertRedirect(http.browse(path), ELSEWHERE);
    assertRedirect(http.browse(path), ELSEWHERE);

    assertThat(http.browse(path).statusCode()).isEqualTo(429);
  }

  @Test
  @DisplayName("The log says that a request was redirected, and not where to")
  void logsNoLocation(CapturedOutput output) {
    http.browse("/found/5");

    await().untilAsserted(() -> assertThat(output).contains("303"));
    assertThat(output).doesNotContain("search.example.org");
  }

  private static void assertRedirect(HttpResponse<String> response, String location) {
    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location")).isEqualTo(location);
  }

  /**
   * The headers that say something about the answer. The entity tag of another domain differs; that
   * of a description does not depend on the setting ({@link ConfigurationVersionTest}).
   */
  private static Map<String, List<String>> headers(HttpResponse<String> response) {
    Map<String, List<String>> headers = new HashMap<>(response.headers().map());
    headers.keySet().removeAll(List.of("date", "etag"));
    return headers;
  }
}
