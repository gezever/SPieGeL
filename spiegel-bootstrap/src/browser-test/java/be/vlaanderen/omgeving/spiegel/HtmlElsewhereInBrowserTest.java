package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Stories 1 to 3 of feature 009, in Chromium and Firefox. */
@SpringBootTest(webEnvironment = WebEnvironment.DEFINED_PORT)
class HtmlElsewhereInBrowserTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  /** The other application. Another port is another site for a browser. */
  private static final HttpServer APPLICATION = application();

  /** Known before the start, because the public address of the domain has it. */
  private static final String BASE = "http://localhost:" + freePort();

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry registry) {
    STORE.data().createResource(BASE + "/id/product/5").addProperty(RDFS.label, "Vergunning", "nl");
    String endpoint = "spiegel.tenants.example.endpoints.";
    registry.add("server.port", () -> BASE.substring(BASE.lastIndexOf(':') + 1));
    registry.add("spiegel.data-sources.store.kind", () -> "sparql");
    registry.add("spiegel.data-sources.store.url", STORE::url);
    registry.add("spiegel.tenants.example.base", () -> BASE);
    registry.add("spiegel.tenants.example.default-data-source", () -> "store");
    registry.add(endpoint + "thing.kind", () -> "redirect");
    registry.add(endpoint + "thing.path", () -> "/id/{concept}/{id}");
    registry.add(endpoint + "thing.location", () -> "/doc/{concept}/{id}");
    registry.add(endpoint + "product.kind", () -> "document");
    registry.add(endpoint + "product.path", () -> "/doc/product/{id}");
    registry.add(endpoint + "product.resource", () -> "{base}/id/product/{id}");
    registry.add(
        endpoint + "product.html",
        () -> "http://localhost:" + APPLICATION.getAddress().getPort() + "/product/{id}");
  }

  @AfterAll
  static void stop() {
    APPLICATION.stop(0);
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-1.1, AC-1.2, AC-2.6, AC-3.1 a visitor gets the application, its script the data")
  void sendsVisitorsOn(String name) {
    String elsewhere = "http://localhost:" + APPLICATION.getAddress().getPort() + "/product/5";
    try (Playwright playwright = Playwright.create();
        Browser browser =
            (name.equals("firefox") ? playwright.firefox() : playwright.chromium()).launch()) {
      Page page = browser.newPage();
      page.navigate(BASE + "/id/product/5#price");

      assertThat(page.url()).isEqualTo(elsewhere + "#price");
      assertThat(page.title()).isEqualTo("The application");

      // Right after the redirect, which the browser may keep for the same URL
      List<?> answers =
          (List<?>)
              page.evaluate(
                  """
                  async url => {
                    const ask = options => fetch(url, options).then(async r =>
                      [r.status, r.redirected, r.headers.get('Content-Type'), await r.text()]
                        .join(' '));
                    return [
                      await ask({headers: {Accept: 'text/turtle'}}),
                      await ask({headers: {Accept: 'application/ld+json'}}),
                      await ask()
                    ];
                  }""",
                  BASE + "/doc/product/5");
      assertThat(answers).hasSize(3);
      assertThat(answers.toString()).contains("Vergunning");
      assertThat((String) answers.get(0)).startsWith("200 false text/turtle");
      assertThat((String) answers.get(1)).startsWith("200 false application/ld+json");
      assertThat((String) answers.get(2)).startsWith("200 false text/turtle");

      // The data that the browser has now is not in the way of the next visit
      page.navigate(BASE + "/doc/product/5");
      assertThat(page.url()).isEqualTo(elsewhere);

      page.navigate(BASE + "/doc/product/5.html");
      assertThat(page.url()).isEqualTo(BASE + "/doc/product/5.html");
      assertThat(page.locator("h1").textContent()).isEqualTo("Vergunning");
    }
  }

  private static HttpServer application() {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      byte[] page =
          "<!doctype html><title>The application</title>".getBytes(StandardCharsets.UTF_8);
      server.createContext(
          "/product/",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, page.length);
            exchange.getResponseBody().write(page);
            exchange.close();
          });
      server.start();
      return server;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static int freePort() {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
