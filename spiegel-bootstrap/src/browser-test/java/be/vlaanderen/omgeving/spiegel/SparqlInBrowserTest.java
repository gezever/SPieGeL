package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** AC-1.6 of feature 008, in Chromium and Firefox. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:sparql.yml")
class SparqlInBrowserTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  @LocalServerPort private int port;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-1.6 a script of another site can query in every way, and read the answer")
  void answersScripts(String name) {
    try (Playwright playwright = Playwright.create();
        Browser browser =
            (name.equals("firefox") ? playwright.firefox() : playwright.chromium()).launch()) {
      Page page = browser.newPage();
      // Another port is another site for a browser
      page.navigate(STORE.base() + "/nothing");

      List<?> answers =
          (List<?>)
              page.evaluate(
                  """
              async url => {
                const query = 'SELECT ?n { VALUES ?n { 1 2 3 } }';
                const ask = (address, options) => fetch(address, options).then(async r =>
                  [r.status, r.headers.get('Link'), r.headers.get('Content-Type'), await r.text()]
                    .join(' '));
                const type = {'Content-Type': 'application/sparql-query'};
                return [
                  await ask(url + '?query=' + encodeURIComponent(query)),
                  await ask(url, {method: 'POST', body: new URLSearchParams({query})}),
                  await ask(url, {method: 'POST', headers: type, body: query}),
                  await ask(url, {method: 'POST', headers: type, body: 'nonsense'})
                ];
              }""",
                  "http://localhost:" + port + "/_part/sparql");

      assertThat(answers).hasSize(4);
      assertThat(answers.subList(0, 3))
          .allSatisfy(
              answer ->
                  assertThat((String) answer)
                      .startsWith("200 <https://w3id.org/spiegel/ns#IncompleteResult>")
                      .contains("application/sparql-results+json", "\"bindings\""));
      assertThat((String) answers.get(3))
          .startsWith("400 ")
          .contains("invalid-query", "\"line\":1");
    }
  }
}
