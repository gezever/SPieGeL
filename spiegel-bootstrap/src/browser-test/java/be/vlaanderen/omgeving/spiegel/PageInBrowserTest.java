package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.deque.html.axecore.playwright.AxeBuilder;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Browser.NewContextOptions;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.riot.RDFDataMgr;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 7 of feature 005, in Chromium and Firefox. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:pages.yml")
class PageInBrowserTest {

  private static final List<String> BROWSERS = List.of("chromium", "firefox");

  /** Descriptions, one that is incomplete, two pages of a list, and errors. */
  private static final List<String> PAGES =
      List.of(
          "/local/doc/pagina/bedrijf",
          "/local/doc/pagina/vormen",
          "/local/doc/pagina/kwaad",
          "/local/doc/pagina/lang",
          "/local/doc/collectie/klein",
          "/local/low/doc/bedrijf",
          "/local/doc/collectie/klein?_property=ex:deel&_page=2",
          "/local/doc/collectie/enkel?_property=ex:deel",
          "/local/nothing",
          "/local/doc/pagina/bedrijf?_format=xyz");

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  private static Playwright playwright;
  private static Map<String, Browser> browsers;

  @LocalServerPort private int port;
  private BrowserContext context;

  static {
    Model data = STORE.data();
    Lists.addTo(data);
    RDFDataMgr.read(data, "pages.ttl");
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
    context.close();
  }

  static Stream<Arguments> pages() {
    return BROWSERS.stream()
        .flatMap(browser -> PAGES.stream().map(page -> Arguments.of(browser, page)));
  }

  @ParameterizedTest
  @MethodSource("pages")
  @DisplayName("AC-7.1 an automated check for WCAG 2.1 A and AA finds nothing")
  void isAccessible(String browser, String path) {
    Page page = open(browser, new NewContextOptions(), path);

    var results =
        new AxeBuilder(page)
            .withTags(List.of("wcag2a", "wcag2aa", "wcag21a", "wcag21aa"))
            .analyze();

    assertThat(results.getPasses()).hasSizeGreaterThan(5);
    assertThat(results.getViolations()).as("%s", results.getViolations()).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("pages")
  @DisplayName("AC-7.2 a keyboard reaches every link, visibly, and first the one to the content")
  void worksWithKeyboard(String browser, String path) {
    Page page = open(browser, new NewContextOptions(), path);
    int links = page.locator("a[href]").count();

    for (int i = 0; i < links; i++) {
      page.keyboard().press("Tab");
      ElementHandle focused = page.evaluateHandle("document.activeElement").asElement();
      assertThat(focused.evaluate("e => [...document.querySelectorAll('a[href]')].indexOf(e)"))
          .as("link %d", i)
          .isEqualTo(i);
      assertThat(
              (Boolean)
                  focused.evaluate(
                      """
                      e => {
                        const style = getComputedStyle(e);
                        const box = e.getBoundingClientRect();
                        return style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) >= 2
                          && box.width > 0 && box.left >= 0 && box.bottom > 0
                          && box.top < innerHeight;
                      }"""))
          .as("the focus on link %d can be seen", i)
          .isTrue();
    }

    page.reload();
    page.keyboard().press("Tab");
    page.keyboard().press("Enter");
    assertThat(page.evaluate("document.activeElement.id")).isEqualTo("content");
  }

  @ParameterizedTest
  @MethodSource("pages")
  @DisplayName("AC-7.4 nothing has to be scrolled sideways on a screen of 320 pixels")
  void fitsOnNarrowScreen(String browser, String path) {
    Page page = open(browser, new NewContextOptions().setViewportSize(320, 640), path);

    assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320);
  }

  @ParameterizedTest
  @MethodSource("pages")
  @DisplayName(
      "AC-7.5, AC-7.6 the browser asks nothing elsewhere, runs nothing and reports nothing")
  void asksNothingElsewhere(String browser, String path) {
    context = browsers.get(browser).newContext();
    Page page = context.newPage();
    List<String> requests = new ArrayList<>();
    List<String> messages = new ArrayList<>();
    page.onRequest(request -> requests.add(request.url()));
    page.onConsoleMessage(
        message -> {
          // Browsers report the status of an error page. Firefox also reports that the policy stops
          // it from fetching the next page of a list, which it does because of the Link header
          String text = message.text();
          if (!text.contains("the server responded with a status of 40")
              && !(text.contains("(default-src)") && text.contains("&_page=3 because"))) {
            messages.add(text);
          }
        });
    page.onDialog(
        dialog -> {
          messages.add("dialog: " + dialog.message());
          dialog.dismiss();
        });
    page.navigate(url(path));
    page.waitForLoadState();

    assertThat(requests)
        .allMatch(url -> url.startsWith(url("/local/")))
        .noneMatch(url -> url.contains("_page=3"));
    // The page and the stylesheet; whether a browser without a window asks for the icon differs
    assertThat(requests).hasSizeBetween(2, 3);
    assertThat(messages).isEmpty();
    assertThat(page.evaluate("getComputedStyle(document.querySelector('main')).paddingTop"))
        .as("the stylesheet is used")
        .isEqualTo("16px");
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-7.5 the policy stops scripts, and requests to another host")
  void blocksWhatGetsIn(String browser) {
    Page page = open(browser, new NewContextOptions(), "/local/doc/pagina/kwaad");
    List<String> answered = new ArrayList<>();
    page.onResponse(response -> answered.add(response.url()));

    page.evaluate(
        """
        () => new Promise(done => {
          window.blocked = [];
          document.addEventListener('securitypolicyviolation', event => {
            window.blocked.push(event.effectiveDirective);
            if (window.blocked.length === 3) done();
          });
          const script = document.createElement('script');
          script.textContent = 'window.ran = true';
          document.body.append(script);
          const link = document.createElement('a');
          link.setAttribute('onclick', 'window.ran = true');
          document.body.append(link);
          link.click();
          const image = document.createElement('img');
          image.src = 'http://127.0.0.2:9/x.png';
          document.body.append(image);
          setTimeout(done, 5000);
        })""");

    assertThat(page.evaluate("window.ran === undefined")).isEqualTo(true);
    assertThat(page.evaluate("window.blocked.sort().join(' ')"))
        .isEqualTo("img-src script-src-attr script-src-elem");
    assertThat(answered).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-6.3, AC-7.6 what looks like HTML in the data is text, also in the JSON-LD")
  void showsDataAsText(String browser) {
    Page page = open(browser, new NewContextOptions(), "/local/doc/pagina/kwaad");

    assertThat(page.locator("h1").innerText()).isEqualTo("</title></h1><script>alert(1)</script>");
    assertThat(page.locator("script").count()).isEqualTo(1);
    assertThat(page.locator("[onclick]").count()).isZero();
    var json = JsonParserFactory.getJsonParser();
    assertThat(json.parseMap(page.locator("script").textContent()))
        .isEqualTo(json.parseMap(new Http(port).get("/local/doc/pagina/kwaad.jsonld").body()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("NFR-ARCH-07 the page is the same without JavaScript")
  void worksWithoutJavaScript(String browser) {
    String path = "/local/doc/pagina/bedrijf";
    String with = open(browser, new NewContextOptions(), path).locator("body").innerText();
    context.close();
    Page page = open(browser, new NewContextOptions().setJavaScriptEnabled(false), path);

    assertThat(page.locator("body").innerText()).isEqualTo(with).contains("Voorbeeldbedrijf");
  }

  private Page open(String browser, NewContextOptions options, String path) {
    context = browsers.get(browser).newContext(options);
    Page page = context.newPage();
    Response response = page.navigate(url(path));
    assertThat(response.headerValue("content-type")).startsWith("text/html");
    return page;
  }

  private String url(String path) {
    return "http://localhost:" + port + path;
  }
}
