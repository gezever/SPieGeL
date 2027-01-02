package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import java.util.ArrayList;
import java.util.List;
import org.apache.jena.riot.RDFDataMgr;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Feature 013, in Chromium and Firefox: a visitor stays in the environment. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:links.yml")
class LinksInBrowserTest {

  private static final String HERE = "https://test.example.org";
  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    RDFDataMgr.read(STORE.data(), "links.ttl");
  }

  @LocalServerPort private int port;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-1.1, AC-2.1 a click stays in the environment, and the page shows the IRI")
  void staysInEnvironment(String name) {
    try (Playwright playwright = Playwright.create()) {
      BrowserType type = name.equals("firefox") ? playwright.firefox() : playwright.chromium();
      try (Browser browser = type.launch()) {
        Page page = browser.newPage();
        page.setDefaultTimeout(10_000);
        List<String> elsewhere = new ArrayList<>();
        // The test stands in for the proxy that has the public address
        page.route(
            "**/*",
            route -> {
              String url = route.request().url();
              if (url.startsWith(HERE + "/")) {
                APIResponse response = fetch(route, url);
                if (response.status() == 303) {
                  // Playwright would send the browser to the real host
                  response = fetch(route, response.headers().get("location"));
                }
                route.fulfill(new Route.FulfillOptions().setResponse(response));
              } else {
                elsewhere.add(url);
                route.abort();
              }
            });
        page.navigate(HERE + "/doc/product/5");

        var link = page.locator("main > dl > div > dd > a:text-is('Product zes')").first();
        assertThat(link.getAttribute("title")).isEqualTo("https://data.example.org/id/product/6");
        link.click();
        page.waitForURL(HERE + "/id/product/6");

        assertThat(page.locator("h1").textContent()).isEqualTo("Product zes");
        assertThat(page.locator("p.uri").textContent())
            .isEqualTo("https://data.example.org/id/product/6");
        assertThat(elsewhere).isEmpty();
      }
    }
  }

  /** What SPieGeL answers to a request for a public URL. */
  private APIResponse fetch(Route route, String url) {
    assertThat(url).startsWith(HERE + "/");
    String inside = "http://localhost:" + port + "/with" + url.substring(HERE.length());
    return route.fetch(new Route.FetchOptions().setUrl(inside).setMaxRedirects(0));
  }
}
