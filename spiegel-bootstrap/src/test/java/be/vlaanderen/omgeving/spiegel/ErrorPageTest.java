package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.BROWSER;
import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.jena.riot.RDFDataMgr;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.IContext;

/** Story 5 of feature 005: errors for people. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:pages.yml")
class ErrorPageTest {

  private static final String IDENTIFIER = "urn:uuid:[0-9a-f-]{36}";
  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    RDFDataMgr.read(STORE.data(), "pages.ttl");
  }

  @LocalServerPort private int port;
  @MockitoSpyBean private ITemplateEngine templates;
  private Http http;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeEach
  void connect() {
    http = new Http(port);
  }

  @ParameterizedTest
  @CsvSource({
    "/nothing, nl, Deze pagina bestaat niet, Voorbeelddomein",
    "/doc/pagina/onbekend, nl, Deze pagina bestaat niet, Voorbeelddomein",
    "/doc/pagina/oven?_property=ex:x, nl, Deze pagina bestaat niet, Voorbeelddomein",
    "/english/nothing, en, This page does not exist, Example",
  })
  @DisplayName("AC-5.1 what does not exist gives a page that does not say why")
  void answersNotFound(String path, String language, String title, String tenant) {
    var response = http.browse(path);

    Document page = assertPage(response, 404, language);
    assertThat(page.select("h1").text()).isEqualTo(title);
    assertThat(page.title()).isEqualTo(title + " - " + tenant);
    assertThat(page.select("header").text()).isEqualTo(tenant);
    assertThat(header(response, "Cache-Control")).isEqualTo("max-age=300, public");
    // The same page for every reason, but for the identifier
    assertThat(withoutIdentifier(response))
        .isEqualTo(withoutIdentifier(http.browse(language.equals("en") ? "/english/x" : "/x")));
  }

  @Test
  @DisplayName("AC-5.1 without a domain, the page is in English")
  void answersWithoutTenant() {
    var response = http.send("GET", "unknown.example", "/nothing", "Accept", BROWSER);

    Document page = assertPage(response, 404, "en");
    assertThat(page.title()).isEqualTo("This page does not exist");
    assertThat(page.select("link, header")).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "GET, /doc/pagina/oven?_page=2, 400, Deze aanvraag is niet geldig, Controleer het adres.",
    "POST, /doc/pagina/oven, 405, Dit kan hier niet, Opnieuw proberen helpt niet.",
    "GET, /doc/pagina/oven?_format=xyz, 406, Niet beschikbaar in dit formaat, helpt niet.",
    "GET, /failing/oven, 502, De gegevens zijn niet bereikbaar, Probeer het later opnieuw.",
    "GET, /silent/oven, 504, Het duurde te lang, Probeer het straks opnieuw.",
  })
  @DisplayName("AC-5.2 a page says what happened and whether to try again, with the identifier")
  void answersOtherErrors(String method, String path, int status, String title, String again) {
    var response = http.send(method, HOST, path, "Accept", BROWSER);

    Document page = assertPage(response, status, "nl");
    assertThat(page.select("h1").text()).isEqualTo(title);
    assertThat(page.select("main").text()).contains(again);
    assertThat(response.body()).doesNotContain(StubSparqlEndpoint.SECRET, "??");
    // The status and the headers are those of the error in JSON
    var json = http.send(method, HOST, path, "Accept", "text/turtle");
    assertThat(json.statusCode()).isEqualTo(status);
    for (String name : new String[] {"Cache-Control", "Allow", "Vary"}) {
      assertThat(header(response, name)).as(name).isEqualTo(header(json, name));
    }
  }

  @Test
  @DisplayName("AC-5.2 a busy data source gives a page with the time to wait")
  void saysThatItIsBusy() {
    STORE.hold();
    try {
      var first =
          CompletableFuture.runAsync(() -> http.browse("/full/oven"), Thread::startVirtualThread);
      await()
          .untilAsserted(
              () -> {
                var response = http.browse("/full/zuivering");
                Document page = assertPage(response, 503, "nl");
                assertThat(page.select("h1").text()).isEqualTo("Het is te druk");
                assertThat(page.select("main").text())
                    .containsPattern(
                        "over " + header(response, "Retry-After") + " seconden? opnieuw");
              });
      assertThat(first).isNotDone();
    } finally {
      STORE.release();
    }
  }

  @Test
  @DisplayName("AC-5.2 a client over its limit reads how long to wait")
  void saysHowLongToWait() {
    http.browse("/limited/doc/pagina/oven");
    var response = http.browse("/limited/doc/pagina/oven");

    Document page = assertPage(response, 429, "nl");
    assertThat(page.select("h1").text()).isEqualTo("Te veel aanvragen");
    assertThat(page.select("main").text())
        .contains("Probeer het over " + header(response, "Retry-After") + " seconden opnieuw.");
  }

  @ParameterizedTest
  @CsvSource({
    "/nothing, text/turtle, true",
    "/nothing, application/ld+json, true",
    "/nothing, image/png, true",
    "/nothing, text/html;q=x, true",
    "/nothing, 'text/turtle, text/html;q=0.9', true",
    "/doc/pagina/onbekend.ttl, text/html, false",
    "/doc/pagina/onbekend?_format=jsonld, text/html, false",
    "/doc/pagina/onbekend.ttl?_format=ttl, text/html, false",
    "/doc/pagina/oven.ttl?_format=nt, text/turtle, true",
  })
  @DisplayName("AC-5.3 a client that asked for another format gets JSON")
  void answersJson(String path, String accept, boolean varies) {
    var response = http.get(path, "Accept", accept);

    assertThat(header(response, "Content-Type")).isEqualTo("application/problem+json");
    assertThat(header(response, "Vary")).isEqualTo(varies ? "Accept" : null);
    assertThat(header(response, "Content-Security-Policy")).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    "/nothing, */*, true",
    "/nothing, 'text/html;q=0.9, image/png', true",
    "/doc/pagina/onbekend.html, text/turtle, false",
    "/doc/pagina/onbekend?_format=html, text/turtle, false",
    "/doc/pagina/oven.ttl?_format=nt, text/html, true",
  })
  @DisplayName("AC-5.1, AC-5.3 a client that would have got a page gets one")
  void answersPage(String path, String accept, boolean varies) {
    var response = http.get(path, "Accept", accept);

    assertThat(header(response, "Content-Type")).isEqualTo("text/html;charset=UTF-8");
    assertThat(response.headers().allValues("Vary"))
        .isEqualTo(varies ? List.of("Accept") : List.of());
    assertPage(http.exchange("GET", HOST, "/nothing"), 404, "nl");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/%3Cscript%3Ealert(1)%3C/script%3E",
        "/doc/pagina/oven?_format=%3Cscript%3Ealert(1)%3C/script%3E",
        "/doc/pagina/oven?_property=%3Cb%3Ealert(1)&_page=%22onclick=%22alert(1)",
        "/doc/pagina/$%7B7*7%7D%5B%5B$%7B7*7%7D%5D%5D",
      })
  @DisplayName("AC-5.4 nothing of the request is on the page")
  void showsNothingOfRequest(String path) {
    var response = http.get(path, "Accept", BROWSER + ", x/alert");

    assertThat(response.statusCode()).isBetween(400, 499);
    assertThat(header(response, "Content-Type")).startsWith("text/html");
    assertThat(withoutIdentifier(response))
        .doesNotContain("alert", "script", "onclick", "7*7", "49");
  }

  @Test
  @DisplayName("AC-5.2, AC-5.4 so is that of a request that Tomcat refuses")
  void answersForTomcat() throws IOException {
    String response = http.rawRequest("GET /doc/%zz HTTP/1.1", "Accept: text/html");

    assertThat(response)
        .startsWith("HTTP/1.1 400")
        .contains("Content-Type: text/html;charset=UTF-8", "Content-Language: nl", "Vary: Accept")
        .contains("Content-Security-Policy: default-src 'none'", "Access-Control-Allow-Origin: *")
        .contains("<h1>Deze aanvraag is niet geldig</h1>")
        .doesNotContain("%zz", "Tomcat");
    assertThat(http.rawRequest("GET /doc/%zz HTTP/1.1", "Accept: text/turtle"))
        .contains("application/problem+json");
    // The line that Tomcat cannot read comes before Accept
    assertThat(http.rawRequest("GET /<b> HTTP/1.1", "Accept: text/html"))
        .contains("application/problem+json");
    // Refused by Tomcat, and answered through the error path
    assertPage(http.send("TRACE", HOST, "/doc/pagina/oven", "Accept", BROWSER), 405, "nl");
  }

  @Test
  @DisplayName("AC-5.5 an error while a page is made gives a whole error page")
  void answersFailureOfPage(CapturedOutput output) {
    doThrow(new IllegalStateException("secret detail"))
        .when(templates)
        .process(eq("spiegel/description"), any(IContext.class));

    var response = http.browse("/doc/pagina/oven");

    Document page = assertPage(response, 500, "nl");
    assertThat(page.select("h1").text()).isEqualTo("Er ging iets mis");
    assertThat(response.body()).doesNotContain("secret", "Exception");
    assertThat(header(response, "Cache-Control")).isEqualTo("no-store");
    assertThat(header(response, "ETag")).isNull();
    assertThat(response.headers().allValues("Link")).isEmpty();
    // The log entry is written after the response
    await().untilAsserted(() -> assertThat(output).contains("secret detail"));
  }

  @Test
  @DisplayName("AC-5.5 if the error page cannot be made either, the error is JSON")
  void fallsBackToJson() {
    doThrow(new IllegalStateException("secret detail"))
        .when(templates)
        .process(eq("spiegel/error"), any(IContext.class));

    var response = http.browse("/nothing");

    assertProblem(response, 404, "not-found");
    assertThat(header(response, "Content-Security-Policy")).isNull();
  }

  private static Document assertPage(HttpResponse<String> response, int status, String language) {
    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(header(response, "Content-Type")).isEqualTo("text/html;charset=UTF-8");
    assertThat(header(response, "Content-Language")).isEqualTo(language);
    assertThat(header(response, "Content-Security-Policy")).startsWith("default-src 'none'");
    assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo("*");
    assertThat(response.body()).endsWith("</html>\n");
    Document page = Jsoup.parse(response.body());
    assertThat(page.select("html").attr("lang")).isEqualTo(language);
    assertThat(page.select("main .uri").text()).matches(IDENTIFIER);
    return page;
  }

  private static String withoutIdentifier(HttpResponse<String> response) {
    return response.body().replaceAll(IDENTIFIER, "");
  }
}
