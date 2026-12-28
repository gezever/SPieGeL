package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Lists.DEEL;
import static be.vlaanderen.omgeving.spiegel.Lists.DOC;
import static be.vlaanderen.omgeving.spiegel.Lists.memberUri;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Story 4 of feature 005: the pages of a list for people. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:lists.yml")
class ListInHtmlTest {

  private static final String PARTS = "/doc/collectie/klein?_property=ex:deel";
  private static final String PARTS_URI = DOC + "collectie/klein?_property=ex:deel";

  /** Longer than what Spring's expressions can put together. */
  private static final String LONG = "n".repeat(100_001);

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Model data = STORE.data();
    Lists.addTo(data);
    data.createResource(DEEL).addProperty(RDFS.label, "deel", "nl");
    data.createResource(Lists.EX + "Dossier").addProperty(RDFS.label, "Dossier", "nl");
    // A member with two classes, and one whose IRI is no link
    data.createResource(memberUri(3)).addProperty(RDF.type, data.createResource(Lists.EX + "Akte"));
    data.createResource(Lists.EX + "Akte").addProperty(RDFS.label, "Akte", "nl");
    var odd = data.createResource(Lists.ID + "collectie/vreemd");
    data.createResource(Lists.ID + "collectie/lang")
        .addProperty(RDFS.label, LONG)
        .addProperty(data.createProperty(DEEL), data.createResource(memberUri(1)));
    for (String uri : List.of("urn:x:1", "https://example.org/a")) {
      odd.addProperty(data.createProperty(DEEL), data.createResource(uri));
    }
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

  @Test
  @DisplayName("AC-4.1 the last value of a property that goes on is a link to the list")
  void linksToList() {
    Document page = page("/doc/collectie/groot");

    var members =
        page.select("main > dl > div").stream()
            .filter(property -> property.select("dt").text().equals("ex:lid"))
            .findFirst()
            .orElseThrow();
    var last = members.select("> dd").last();
    assertThat(last.text()).isEqualTo("Alle waarden van ex:lid");
    assertThat(last.select("a").attr("href")).isEqualTo(DOC + "collectie/groot?_property=ex:lid");
    assertThat(page("/doc/collectie/enkel").select("a.all")).isEmpty();
  }

  @Test
  @DisplayName("AC-4.2, AC-4.3 a page has the names and types of its members, in order")
  void showsMembers() {
    Document page = page(PARTS + "&_page=2");

    assertThat(page.select("h1").text()).isEqualTo("klein");
    assertThat(page.select("h1 a").attr("href")).isEqualTo(DOC + "collectie/klein");
    assertThat(page.select("h2").first().text()).isEqualTo("Alle waarden van deel, pagina 2");
    assertThat(page.title()).isEqualTo("klein - deel, pagina 2 - data.example.org");
    assertThat(page.select(".members li").eachText())
        .containsExactly("Dossier 3 (Akte, Dossier)", "Dossier 4 (Dossier)");
    assertThat(page.select(".members a").eachAttr("href"))
        .containsExactly(memberUri(3), memberUri(4));
  }

  @ParameterizedTest
  @CsvSource({
    "1, 'Volgende pagina 2'",
    "2, 'Eerste pagina 1, Vorige pagina 1, Volgende pagina 3'",
    "3, 'Eerste pagina 1, Vorige pagina 2'"
  })
  @DisplayName("AC-4.2 a page links to those next to it, as far as they exist")
  void linksToPages(int number, String expected) {
    Document page = page(PARTS + "&_page=" + number);

    List<String> links =
        page.select("nav a").stream()
            .map(link -> link.text() + " " + link.attr("href").replace(PARTS_URI + "&_page=", ""))
            .toList();
    assertThat(String.join(", ", links)).isEqualTo(expected);
  }

  @Test
  @DisplayName("AC-4.2 a list of one page has no links to pages")
  void leavesOutNavigation() {
    assertThat(page("/doc/collectie/enkel?_property=ex:deel").select("nav")).isEmpty();
  }

  @Test
  @DisplayName("AC-4.2 a member whose IRI is no link is shown as text")
  void showsOtherMembers() {
    Document page = page("/doc/collectie/vreemd?_property=ex:deel");

    assertThat(page.select(".members li").eachText())
        .containsExactly("https://example.org/a", "urn:x:1");
    assertThat(page.select(".members a")).hasSize(1);
  }

  @Test
  @DisplayName("AC-4.4 the canonical URL is that of the page, which search engines leave alone")
  void hasCanonicalUrl() {
    for (String path :
        List.of(PARTS, PARTS + "&_page=1", "/doc/collectie/klein.html?_property=ex:deel&_page=1")) {
      Document page = page(path);
      assertThat(page.select("link[rel=canonical]").attr("href")).isEqualTo(PARTS_URI + "&_page=1");
      assertThat(page.select("meta[name=robots]").attr("content")).isEqualTo("noindex");
      assertThat(page.select("link[rel=alternate]").first().attr("href"))
          .isEqualTo(DOC + "collectie/klein.ttl?_property=ex:deel&_page=1");
    }
    assertThat(page("/doc/collectie/klein").select("meta[name=robots]")).isEmpty();
  }

  @Test
  @DisplayName("AC-4.2 a full page has all its members, and the data as JSON-LD")
  void showsFullPage() {
    Document page = page("/doc/collectie/groot?_property=ex:lid&_page=2");

    assertThat(page.select(".members a").eachAttr("href"))
        .isEqualTo(IntStream.rangeClosed(101, 200).mapToObj(Lists::memberUri).toList());
    assertThat(page.selectFirst("script").data()).contains("\"Collection\"", memberUri(200));
    assertThat(page.select("h2").first().text()).isEqualTo("Alle waarden van ex:lid, pagina 2");
  }

  @Test
  @DisplayName("AC-1.6 a page that leaves out labels says so")
  void saysThatDataIsMissing() {
    String list = "/doc/collectie/groot?_property=ex:lid";

    assertThat(page("/low" + list).select("main > .notice").text())
        .startsWith("Op deze pagina ontbreken gegevens");
    assertThat(page(list).select(".notice")).isEmpty();
  }

  @Test
  @DisplayName("AC-4.2 the name of a resource can have any length")
  void showsLongName() {
    assertThat(page("/doc/collectie/lang?_property=ex:deel").title())
        .isEqualTo(LONG + " - deel, pagina 1 - data.example.org");
  }

  private Document page(String path) {
    var response = http.browse(path);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return Jsoup.parse(response.body());
  }
}
