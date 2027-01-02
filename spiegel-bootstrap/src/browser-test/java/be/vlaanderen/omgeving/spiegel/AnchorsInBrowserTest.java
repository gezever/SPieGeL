package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.PublicAddress.HERE;
import static org.assertj.core.api.Assertions.assertThat;

import com.deque.html.axecore.playwright.AxeBuilder;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import java.util.List;
import java.util.Map;
import org.apache.jena.riot.RDFDataMgr;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Feature 014, in Chromium and Firefox: a browser goes to the term. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:links.yml")
class AnchorsInBrowserTest {

  private static final String NAMES = HERE + "/ns/names";
  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  private static Playwright playwright;
  private static Map<String, Browser> browsers;

  @LocalServerPort private int port;
  private Page page;

  static {
    RDFDataMgr.read(STORE.data(), "terms.ttl");
  }

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @BeforeAll
  static void start() {
    playwright = Playwright.create();
    browsers =
        Map.of(
            "chromium", playwright.chromium().launch(), "firefox", playwright.firefox().launch());
  }

  @AfterAll
  static void stop() {
    if (playwright != null) {
      playwright.close();
    }
  }

  @AfterEach
  void close() {
    page.close();
  }

  @ParameterizedTest
  @CsvSource({
    "chromium, Last, Laatste",
    "firefox, Last, Laatste",
    "chromium, Bare, Kaal",
    "firefox, Bare, Kaal",
    "chromium, oppervlakté, Met accent",
    "firefox, oppervlakté, Met accent",
    "chromium, a%2Fb%20c, Gecodeerd",
    "firefox, a%2Fb%20c, Gecodeerd",
    "chromium, oppervlakté%2Fbodem, Allebei",
    "firefox, oppervlakté%2Fbodem, Allebei",
    "chromium, content, Term content",
    "firefox, content, Term content",
    "chromium, b1, Term b1",
    "firefox, b1, Term b1"
  })
  @DisplayName(
      "AC-1.1, AC-1.3, AC-2.1, AC-3.1 the URI of a term opens the page at that term, marked")
  void opensAtTerm(String browser, String fragment, String label) {
    open(browser, NAMES + "#" + fragment);

    assertArrivedAt(label);
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-1.2 a link on another page, and one on the same page, lead to the term")
  void followsLink(String browser) {
    open(browser, HERE + "/doc/product/9");
    page.locator("main a:text-is('Kaal')").click();
    page.waitForURL(NAMES + "#Bare");
    assertArrivedAt("Kaal");

    page.navigate(NAMES);
    page.locator("main section a:text-is('Kaal')").first().click();
    assertArrivedAt("Kaal");
  }

  @ParameterizedTest
  @CsvSource({
    "chromium, names#Nothing",
    "firefox, names#Nothing",
    "chromium, few#b1",
    "firefox, few#b1",
    "chromium, few#b2",
    "firefox, few#b2",
    "chromium, few#content",
    "firefox, few#content"
  })
  @DisplayName("AC-1.5 a fragment that is no term opens the top of the page")
  void opensTop(String browser, String path) {
    open(browser, HERE + "/ns/" + path);

    assertThat(page.evaluate("document.querySelector(':target')")).isNull();
    assertThat(page.evaluate("scrollY")).isEqualTo(0);
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-3.1 the link to the content and those to blank nodes still work")
  void keepsOwnLinks(String browser) {
    open(browser, NAMES);
    page.keyboard().press("Tab");
    page.keyboard().press("Enter");
    assertThat(page.evaluate("document.activeElement.tagName")).isEqualTo("MAIN");

    page.locator("main dd a[href='#%5Eb1']").click();
    assertThat(page.evaluate("document.querySelector(':target').textContent").toString())
        .contains("twice on the page");
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName(
      "AC-2.3 an automated check for WCAG 2.1 A and AA finds nothing, and the page is narrow")
  void isAccessible(String browser) {
    open(browser, NAMES + "#Last");

    var results =
        new AxeBuilder(page)
            .withTags(List.of("wcag2a", "wcag2aa", "wcag21a", "wcag21aa"))
            .analyze();
    assertThat(results.getPasses()).hasSizeGreaterThan(5);
    assertThat(results.getViolations()).as("%s", results.getViolations()).isEmpty();

    page.setViewportSize(320, 640);
    assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320);
  }

  private void assertArrivedAt(String label) {
    page.waitForFunction("document.querySelector(':target') !== null");
    assertThat(page.evaluate("document.querySelector(':target > h2').textContent"))
        .isEqualTo(label);
    assertThat(
            (Boolean)
                page.evaluate(
                    """
                    () => {
                      const term = document.querySelector(':target');
                      const top = term.getBoundingClientRect().top;
                      const mark = getComputedStyle(term);
                      return mark.outlineStyle === 'solid'
                        && top >= parseFloat(mark.outlineWidth) && top < innerHeight / 2;
                    }"""))
        .as("the term is in sight, with the whole mark")
        .isTrue();
  }

  private void open(String browser, String url) {
    page = browsers.get(browser).newPage(new Browser.NewPageOptions().setViewportSize(1000, 400));
    page.setDefaultTimeout(10_000);
    PublicAddress.of(page, port);
    page.navigate(url);
  }
}
