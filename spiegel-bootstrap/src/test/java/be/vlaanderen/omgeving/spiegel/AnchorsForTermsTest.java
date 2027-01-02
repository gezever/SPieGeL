package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.apache.jena.riot.RDFDataMgr;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Feature 014: go straight to a term of a vocabulary. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:links.yml")
class AnchorsForTermsTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    RDFDataMgr.read(STORE.data(), "vocabulary.ttl");
    RDFDataMgr.read(STORE.data(), "terms.ttl");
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
  }

  @ParameterizedTest
  @CsvSource({
    "A, Eerste",
    "Bare, Kaal",
    "b1, Term b1",
    "content, Term content",
    "oppervlakté, Met accent",
    "a%2Fb%20c, Gecodeerd",
    "Last, Laatste"
  })
  @DisplayName(
      "AC-1.1, AC-1.3, AC-2.2, AC-3.1 each term has its fragment as the name of its anchor")
  void hasAnchor(String fragment, String label) {
    // Also where the data has the URIs of another environment
    for (String tenant : new String[] {"/with", "/production"}) {
      Element term = page(tenant + "/ns/names").getElementById(fragment);

      assertThat(term.tagName()).isEqualTo("section");
      assertThat(term.select("h2").text()).isEqualTo(label);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/with/ns/names", "/with/ns/model", "/with/self/one", "/with/id-less"})
  @DisplayName("AC-3.2 every anchor is there once, and every link within the page has one")
  void hasUniqueAnchors(String path) {
    Document page = Jsoup.parse(http.browse(path).body());

    assertThat(page.select("[id]").eachAttr("id")).doesNotHaveDuplicates();
    for (Element link : page.select("a[href^=#]")) {
      assertThat(page.getElementById(link.attr("href").substring(1))).isNotNull();
    }
  }

  @Test
  @DisplayName("AC-3.1 the link to the content gives way to a term with that name")
  void keepsLinkToContent() {
    Document page = page("/with/ns/names");

    assertThat(page.select("a.skip").attr("href")).isEqualTo("#content-1");
    assertThat(page.select("main").attr("id")).isEqualTo("content-1");
    assertThat(page.select("dl[id], span[id]").eachAttr("id")).containsExactly("b2");
    assertThat(page.select("a[href=#b2]")).hasSize(1);
  }

  @Test
  @DisplayName(
      "AC-1.4, AC-3.3 the vocabulary itself and other pages have no more anchors than before")
  void leavesOtherPages() {
    assertThat(page("/with/ns/names").select("h1[id]")).isEmpty();

    Document product = page("/with/doc/product/9");
    assertThat(product.select("[id]").eachAttr("id")).containsExactly("content");
    assertThat(product.select("a.skip").attr("href")).isEqualTo("#content");
  }

  private Document page(String path) {
    HttpResponse<String> response = http.browse(path);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return Jsoup.parse(response.body());
  }
}
