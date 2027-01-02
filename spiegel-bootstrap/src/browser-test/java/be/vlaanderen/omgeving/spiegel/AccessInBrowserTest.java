package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** What feature 011 expects of a browser, in Chromium and Firefox. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AccessInBrowserTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final StubIdentityProvider LOGIN = new StubIdentityProvider();
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  /** In front of SPieGeL. It adds a token to each request, and the browser never sees it. */
  private static final HttpServer GATEWAY = gateway();

  private static final String BASE = "http://localhost:" + GATEWAY.getAddress().getPort();

  /** The token of who is logged in at the gateway, or {@code null}. */
  private static volatile String session;

  private static volatile int spiegel;

  /** What SPieGeL answered to the gateway. */
  private static final List<String> ANSWERS = new CopyOnWriteArrayList<>();

  @LocalServerPort private int port;

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry registry) {
    add(STORE.data("public"), "iedereen");
    add(STORE.data("internal"), "iedereen");
    add(STORE.data("internal"), "intern");
    String tenant = "spiegel.tenants.example.";
    registry.add("spiegel.identity-providers.login.issuer", LOGIN::issuer);
    registry.add("spiegel.identity-providers.login.audience", () -> StubIdentityProvider.AUDIENCE);
    for (String level : List.of("public", "internal")) {
      registry.add("spiegel.credentials." + level + ".username", () -> level);
      registry.add("spiegel.credentials." + level + ".password", () -> "pw-" + level);
    }
    registry.add("spiegel.data-sources.store.kind", () -> "sparql");
    registry.add("spiegel.data-sources.store.url", () -> STORE.base() + "/levels");
    registry.add("spiegel.data-sources.store.credential-key", () -> "public");
    registry.add("spiegel.data-sources.store.levels.internal.credential-key", () -> "internal");
    registry.add(tenant + "base", () -> BASE);
    registry.add(tenant + "default-data-source", () -> "store");
    registry.add(tenant + "access.identity-provider", () -> "login");
    registry.add(tenant + "access.roles.reader", () -> "internal");
  }

  private static void add(Model data, String note) {
    for (String id : List.of("1", "2")) {
      data.createResource(BASE + "/id/installatie/" + id).addProperty(RDFS.comment, note);
    }
  }

  @AfterAll
  static void stop() {
    GATEWAY.stop(0);
    LOGIN.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-2.3 a script of another site can send a token, and read the answer")
  void answersScripts(String name) {
    try (Playwright playwright = Playwright.create();
        Browser browser = launch(playwright, name)) {
      Page page = browser.newPage();
      // Another port is another site for a browser
      page.navigate(STORE.base() + "/nothing");

      List<?> answers =
          (List<?>)
              page.evaluate(
                  """
                  async ([url, token]) => {
                    const ask = token => fetch(url, {headers: token
                        ? {Authorization: 'Bearer ' + token, Accept: 'application/ld+json'}
                        : {Accept: 'application/ld+json'}}).then(async r =>
                      [r.status, r.headers.get('WWW-Authenticate'), await r.text()].join(' '));
                    return [await ask(), await ask(token), await ask('x.y.z'), await ask()];
                  }""",
                  List.of(
                      "http://localhost:" + port + "/doc/installatie/1",
                      LOGIN.token("somebody", "reader")));

      assertThat(answers).hasSize(4);
      assertThat((String) answers.get(0)).startsWith("200 ").contains("iedereen");
      assertThat((String) answers.get(0)).doesNotContain("intern");
      assertThat((String) answers.get(1)).startsWith("200 ").contains("iedereen", "intern");
      assertThat((String) answers.get(2))
          .startsWith("401 Bearer error=\"invalid_token\"")
          .contains("invalid-token");
      // The browser has not kept the answer that was for the token
      assertThat(answers.get(3)).isEqualTo(answers.get(0));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"chromium", "firefox"})
  @DisplayName("AC-1.9 who logs in or out at a gateway does not see the page of before")
  void showsPageOfNow(String name) {
    spiegel = port;
    session = null;
    try (Playwright playwright = Playwright.create();
        Browser browser = launch(playwright, name)) {
      Page page = browser.newPage();

      assertThat(visit(page)).contains("iedereen").doesNotContain("intern");
      session = LOGIN.token("somebody", "reader");
      assertThat(visit(page)).contains("iedereen", "intern");
      ANSWERS.clear();
      assertThat(visit(page)).contains("iedereen", "intern");
      // Nothing has changed, so the browser used what it had after asking
      assertThat(ANSWERS).contains("/doc/installatie/1 304");
      session = null;
      assertThat(visit(page)).contains("iedereen").doesNotContain("intern");
    }
  }

  /** Comes from another page, because a browser always asks again for the page that it is on. */
  private static String visit(Page page) {
    page.navigate(BASE + "/doc/installatie/2");
    page.navigate(BASE + "/doc/installatie/1");
    return page.locator("main").textContent();
  }

  private static Browser launch(Playwright playwright, String name) {
    return (name.equals("firefox") ? playwright.firefox() : playwright.chromium()).launch();
  }

  private static HttpServer gateway() {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      server.createContext("/", AccessInBrowserTest::forward);
      server.start();
      return server;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void forward(HttpExchange http) throws IOException {
    try (http) {
      HttpRequest.Builder request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + spiegel + http.getRequestURI()));
      for (String name : List.of("Accept", "Accept-Language", "If-None-Match")) {
        http.getRequestHeaders()
            .getOrDefault(name, List.of())
            .forEach(value -> request.header(name, value));
      }
      if (session != null) {
        request.header("Authorization", "Bearer " + session);
      }
      HttpResponse<byte[]> answer =
          CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      ANSWERS.add(http.getRequestURI() + " " + answer.statusCode());
      answer
          .headers()
          .map()
          .forEach(
              (name, values) -> {
                if (!List.of("transfer-encoding", "content-length", "connection", "date")
                    .contains(name.toLowerCase())) {
                  http.getResponseHeaders().put(name, values);
                }
              });
      byte[] body = answer.body();
      http.sendResponseHeaders(answer.statusCode(), body.length == 0 ? -1 : body.length);
      http.getResponseBody().write(body);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
