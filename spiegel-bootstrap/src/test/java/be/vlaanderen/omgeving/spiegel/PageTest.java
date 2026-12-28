package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.BROWSER;
import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.vocabulary.RDFS;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Stories 1 to 3 and 6 to 8 of feature 005: the page of a resource. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:pages.yml")
class PageTest {

  private static final String ID = "https://data.example.org/id/pagina/";
  private static final String DOC = "https://data.example.org/doc/pagina/";
  private static final String COMPANY = "/doc/pagina/bedrijf";

  /** Longer than what Spring's expressions can put together. */
  private static final String LONG = "n".repeat(100_001);

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Model data = STORE.data();
    RDFDataMgr.read(data, "pages.ttl");
    addNamedProperty(data, "veeltalig", 2_000);
    addNamedProperty(data, "overdreven", 10_001);
    data.createResource(ID + "lange-naam")
        .addProperty(RDFS.label, LONG)
        .addProperty(
            data.createProperty("https://example.org/ns/zie"),
            data.createTypedLiteral("x", "https://example.org/types/" + LONG));
  }

  /** Adds a resource with a property that has many labels, of which one is in Dutch. */
  private static void addNamedProperty(Model data, String name, int labels) {
    Property property = data.createProperty("https://example.org/ns/" + name);
    data.createResource(ID + name).addProperty(property, "x");
    // In the middle, so that an answer that is cut off at either end does not have it
    for (int i = 1; i < labels; i++) {
      if (i == labels / 2) {
        property.addProperty(RDFS.label, "Naam", "nl");
      }
      property.addProperty(RDFS.label, "name " + i, "en");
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
    STORE.setBroken(false);
    STORE.queries().clear();
  }

  @Test
  @DisplayName("AC-1.1, AC-8.1 a page has the name of the resource and its URI, without settings")
  void hasNameAndUri() {
    Document page = page("/unnamed/doc/pagina/bedrijf");

    assertThat(page.select("h1").text()).isEqualTo("Voorbeeldbedrijf");
    assertThat(page.title()).isEqualTo("Voorbeeldbedrijf - data.example.org");
    assertThat(page.select("h1 + p").text()).isEqualTo(ID + "bedrijf");
    assertThat(page.select("header").text()).isEqualTo("data.example.org");
    assertThat(page.select("html").attr("lang")).isEqualTo("nl");
  }

  @Test
  @DisplayName("AC-1.2, AC-1.3, AC-1.7 every property once, with all its values, in order")
  void hasEveryValue() {
    Document page = page(COMPANY);

    assertThat(page.select("main > dl > div > dt").eachText())
        .containsExactly(
            "type",
            "label",
            "eigen naam",
            "ex:adres",
            "ex:contact",
            "ex:oppervlakte",
            "ex:vorm",
            "ex:zie",
            "exploiteert",
            "gemaakt op");
    assertThat(values(page, "type")).containsExactly("Fabriek");
    assertThat(values(page, "label"))
        .containsExactly("Voorbeeldbedrijf (nl)", "Example company (en)");
    assertThat(values(page, "eigen naam")).containsExactly("Een naam zonder taal");
    assertThat(values(page, "ex:oppervlakte")).containsExactly("90.5", "1250");
    assertThat(values(page, "gemaakt op")).containsExactly("2026-01-15");
    assertThat(values(page, "ex:vorm"))
        .containsExactly("POINT (4 51) (http://www.opengis.net/ont/geosparql#wktLiteral)");
    assertThat(page.text()).doesNotContain("primaryTopic");
  }

  @Test
  @DisplayName("AC-1.4 a blank node is inside the value that holds it")
  void nestsBlankNodes() {
    Element address = property(page(COMPANY), "ex:adres").selectFirst("dd > dl");

    assertThat(address.select("> div > dt").eachText()).containsExactly("ex:gemeente", "ex:straat");
    assertThat(address.select("dl dl dd").text()).isEqualTo("Voorbeeldgemeente (nl)");
  }

  @Test
  @DisplayName("AC-1.4 lists, shared and empty blank nodes and texts of several lines have a form")
  void showsEveryKindOfValue() {
    Document page = page("/doc/pagina/vormen");

    assertThat(property(page, "ex:lijst").select("dd > ol > li").eachText())
        .containsExactly("een", "Oven");
    assertThat(values(page, "ex:lijst")).contains("(lege lijst)");
    assertThat(values(page, "ex:niets")).containsExactly("(niets bekend)");
    Element shared = property(page, "ex:gedeeld").selectFirst("dd > dl");
    assertThat(shared.text()).endsWith("gedeeld");
    Element reference = property(page, "ex:ook").selectFirst("dd > a");
    assertThat(reference.attr("href")).isEqualTo("#" + shared.id());
    assertThat(reference.text()).isEqualTo("Zie elders op deze pagina");
    assertThat(property(page, "ex:tekst").select("[lang=nl]").first().wholeText())
        .isEqualTo("Eerste regel\n  Tweede regel");
    assertThat(property(page, "ex:tekst").select("[lang=ar]").attr("dir")).isEqualTo("rtl");
  }

  @Test
  @DisplayName("AC-1.5 another subject has a section after the resource")
  void hasSections() {
    Document page = page("/related/oven");

    assertThat(page.select("h1").text()).isEqualTo("Oven");
    assertThat(page.select("main > section:not(.formats) h2").eachText())
        .containsExactly("Voorbeeldbedrijf");
    assertThat(page.select("main > section h2 a").attr("href")).isEqualTo(ID + "bedrijf");
    assertThat(page.select("main > section:not(.formats) dt").eachText())
        .containsExactly("label", "exploiteert");
  }

  @Test
  @DisplayName("AC-1.6 an incomplete description says so at the top")
  void saysThatDataIsMissing() {
    Document incomplete = page("/low/doc/pagina/bedrijf");
    assertThat(incomplete.select("main > .notice").text())
        .startsWith("Op deze pagina ontbreken gegevens");
    // Also if its name is among what is missing
    for (String name : List.of("bedrijf", "vormen")) {
      Document page = page("/low/doc/pagina/" + name);
      assertThat(page.select("h1").text()).isIn("Voorbeeldbedrijf", "Vormen");
    }
    assertThat(page(COMPANY).select(".notice")).isEmpty();
  }

  @Test
  @DisplayName("AC-2.1, AC-2.2, AC-7.3 a link has the best label, or else the IRI, in its language")
  void namesLinks() {
    List<Element> links = property(page(COMPANY), "exploiteert").select("dd a");

    assertThat(links)
        .extracting(link -> link.text() + " " + link.attr("lang"))
        .containsExactly(ID + "leeg ", ID + "naamloos ", "Oven en", "Zuivering nl");
    assertThat(links).extracting(link -> link.attr("href")).contains(ID + "oven", ID + "leeg");
  }

  @Test
  @DisplayName("AC-2.3, AC-8.4 a property has its label from the store, a file or a prefix")
  void namesProperties() {
    Document page = page(COMPANY);

    assertThat(property(page, "exploiteert").select("dt a").attr("href"))
        .isEqualTo("https://example.org/ns/exploiteert");
    // Without files or prefixes of its own, a domain has the shared files and those of the store
    assertThat(page("/unnamed/doc/pagina/bedrijf").select("dt").eachText())
        .contains("gedeelde naam", "ex:oppervlakte", "gemaakt op");
    for (String suffix : List.of(".ttl", ".jsonld", ".rj")) {
      assertThat(http.get(COMPANY + suffix).body())
          .doesNotContain("eigen naam", "gemaakt op", "operates", "Factory");
    }
  }

  @Test
  @DisplayName("AC-2.4 a link to a resource of the domain ends on its page")
  void followsLink() {
    String path = "/id/pagina/oven";
    var redirect = http.browse(path);

    assertThat(redirect.statusCode()).isEqualTo(303);
    assertThat(header(redirect, "Location")).isEqualTo(DOC + "oven");
    assertThat(page("/doc/pagina/oven").select("h1").text()).isEqualTo("Oven");
    // Also with a format
    assertThat(header(http.browse(path + ".html"), "Location")).isEqualTo(DOC + "oven.html");
  }

  @Test
  @DisplayName("AC-2.5 an IRI with another scheme than http(s) is text")
  void linksOnlyToWeb() {
    Document page = page(COMPANY);

    assertThat(values(page, "ex:contact"))
        .containsExactly("javascript:alert(1)", "mailto:info@example.org");
    assertThat(property(page, "ex:contact").select("dd a")).isEmpty();
    assertThat(page.select("a[href]"))
        .allMatch(link -> link.attr("href").matches("(https?://|#).*"));
  }

  @Test
  @DisplayName("AC-2.6 when labels cannot be fetched, nobody keeps the page without them")
  void answersWithoutLabels() {
    String path = "/unnamed/doc/pagina/zuivering";
    STORE.setBroken(true);

    var response = http.browse(path);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(header(response, "Cache-Control")).isEqualTo("no-cache");
    assertThat(header(response, "ETag")).isNull();
    assertThat(Jsoup.parse(response.body()).select("h1").text()).isEqualTo("Zuivering");
    assertThat(response.body()).doesNotContain(StubSparqlEndpoint.SECRET);
    assertThat(http.get(path, "Accept", BROWSER, "If-None-Match", "*").statusCode()).isEqualTo(200);

    STORE.setBroken(false);
    assertThat(header(http.browse(path), "ETag")).isNotNull();
  }

  @Test
  @DisplayName("AC-2.3 a property with very many labels has the best one")
  void namesPropertyWithManyLabels() {
    assertThat(page("/doc/pagina/veeltalig").select("main dt").text()).isEqualTo("Naam");
  }

  @Test
  @DisplayName("AC-2.6 when there are too many labels to read, nobody keeps the page without them")
  void answersWithTooManyLabels() {
    for (int i = 0; i < 2; i++) {
      var response = http.browse("/doc/pagina/overdreven");
      assertThat(header(response, "Cache-Control")).isEqualTo("no-cache");
      assertThat(header(response, "ETag")).isNull();
      assertThat(Jsoup.parse(response.body()).select("main dt").text()).isEqualTo("ex:overdreven");
    }
  }

  @Test
  @DisplayName("AC-1.1 a name and a datatype can have any length")
  void showsLongName() {
    Document page = page("/doc/pagina/lange-naam");

    assertThat(page.select("h1").text()).isEqualTo(LONG);
    assertThat(page.title()).isEqualTo(LONG + " - Voorbeelddomein");
    assertThat(values(page, "ex:zie"))
        .containsExactly("x (https://example.org/types/" + LONG + ")");
  }

  @Test
  @DisplayName("AC-2.7 with a data version, a label is asked for once")
  void asksForLabelsOnce() {
    for (int i = 0; i < 100; i++) {
      page("/counted/doc/pagina/" + List.of("oven", "zuivering", "bedrijf").get(i % 3));
    }

    List<String> questions =
        STORE.queries().stream().filter(query -> query.contains("VALUES ?term")).toList();
    assertThat(questions).hasSizeBetween(1, 3);
    assertThat(String.join("", questions)).containsOnlyOnce("ns/exploiteert>");
    assertThat(STORE.queries()).hasSize(3 + questions.size());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7 | text/html;charset=UTF-8
          text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8 | text/html;charset=UTF-8
          text/html;charset=utf-8                                         | text/html;charset=UTF-8
          */*                                                             | text/html;charset=UTF-8
          text/turtle,application/n-triples;q=0.9,application/ld+json;q=0.8,application/rdf+xml;q=0.7,*/*;q=0.3 | text/turtle
          application/rdf+xml,text/turtle;q=0.9,*/*;q=0.1                 | application/rdf+xml
          application/ld+json                                             | application/ld+json
          text/*;q=0.5,text/turtle                                        | text/turtle
          """)
  @DisplayName("AC-3.1, AC-3.2 browsers get HTML, and RDF libraries what they got before")
  void negotiates(String accept, String type) {
    assertThat(header(http.get(COMPANY, "Accept", accept), "Content-Type")).isEqualTo(type);
  }

  @Test
  @DisplayName("AC-3.3, AC-3.4 HTML has a suffix and a _format, and links to all other formats")
  void hasFormatUrls() {
    for (String path : List.of(COMPANY + ".html", COMPANY + "?_format=html")) {
      var response = http.get(path, "Accept", "text/turtle");
      assertThat(header(response, "Content-Type")).isEqualTo("text/html;charset=UTF-8");
      assertThat(header(response, "Content-Language")).isEqualTo("nl");
      assertThat(header(response, "Vary")).isNull();
      assertThat(response.headers().allValues("Link"))
          .hasSize(7)
          .contains(
              "<" + DOC + "bedrijf.html>; rel=\"alternate\"; type=\"text/html\"",
              "<" + DOC + "bedrijf.json>; rel=\"alternate\"; type=\"application/json\"");
    }
    assertThat(http.browse(COMPANY + ".html?_format=ttl").statusCode()).isEqualTo(400);
  }

  @Test
  @DisplayName("AC-3.5, AC-3.6 a page has a tag of its own, and uses the stored description")
  void usesCache() {
    http.get("/versioned/doc/pagina/hash.nt");
    STORE.queries().clear();
    var response = http.browse("/versioned/doc/pagina/hash");
    assertThat(STORE.queries()).allMatch(query -> query.contains("VALUES ?term"));
    STORE.queries().clear();

    var known =
        http.get(
            "/versioned/doc/pagina/hash",
            "Accept",
            BROWSER,
            "If-None-Match",
            header(response, "ETag"));
    assertThat(known.statusCode()).isEqualTo(304);
    assertThat(known.body()).isEmpty();
    assertThat(STORE.queries()).isEmpty();
    for (String name :
        List.of("Content-Security-Policy", "Content-Language", "Link", "Vary", "Cache-Control")) {
      assertThat(known.headers().allValues(name))
          .isEqualTo(response.headers().allValues(name))
          .isNotEmpty();
    }
  }

  @ParameterizedTest
  @CsvSource({"hash, rdf", "uitspraak, jsonld"})
  @DisplayName("AC-3.7 a page shows what a format cannot express")
  void showsWhatFormatsCannot(String name, String format) {
    assertThat(http.get("/doc/pagina/" + name + "." + format).statusCode()).isEqualTo(406);
    assertThat(page("/doc/pagina/" + name).select("main dt")).hasSizeGreaterThan(1);
  }

  @Test
  @DisplayName("AC-6.1 the head has the canonical URL and the other formats, and so has the page")
  void hasLinksInHead() {
    Document page = page(COMPANY + ".html");

    assertThat(page.select("head link[rel=canonical]").eachAttr("href"))
        .containsExactly(DOC + "bedrijf");
    List<String> urls =
        List.of("ttl", "jsonld", "json", "nt", "rdf", "rj").stream()
            .map(extension -> DOC + "bedrijf." + extension)
            .toList();
    assertThat(page.select("head link[rel=alternate]").eachAttr("href")).isEqualTo(urls);
    assertThat(page.select("head link[rel=alternate]").first().attr("type"))
        .isEqualTo("text/turtle");
    assertThat(page.select(".formats a").eachAttr("href")).isEqualTo(urls);
  }

  @ParameterizedTest
  @ValueSource(strings = {"bedrijf", "kwaad"})
  @DisplayName("AC-6.2, AC-6.3 the page holds the document in JSON-LD, whatever is in it")
  void embedsJsonLd(String name) {
    Document page = page("/doc/pagina/" + name);

    assertThat(page.select("script")).hasSize(1);
    Element script = page.selectFirst("head > script[type=application/ld+json]");
    assertThat(JsonParserFactory.getJsonParser().parseMap(script.data()))
        .isEqualTo(
            JsonParserFactory.getJsonParser()
                .parseMap(http.get("/doc/pagina/" + name + ".jsonld").body()));
    assertThat(script.data()).doesNotContain("<");
  }

  @Test
  @DisplayName("AC-6.4 without JSON-LD there is no block, and no link to it")
  void leavesOutImpossibleJsonLd() {
    Document page = page("/doc/pagina/uitspraak");

    assertThat(page.select("script")).isEmpty();
    assertThat(page.select("a[href*=json], link[href*=json]")).isEmpty();
    assertThat(page.select(".formats a")).hasSize(4);
    assertThat(values(page, "ex:bron")).singleElement().asString().startsWith("<<( <" + ID);
  }

  @Test
  @DisplayName("AC-7.6 data that holds HTML is shown as text")
  void showsHtmlAsText() {
    var response = http.browse("/doc/pagina/kwaad");
    Document page = Jsoup.parse(response.body());

    assertThat(page.select("h1").text()).isEqualTo("</title></h1><script>alert(1)</script>");
    assertThat(page.title()).startsWith("</title></h1><script>alert(1)</script> - ");
    assertThat(values(page, "eigen naam"))
        .containsExactlyInAnyOrder(
            "&lt;b&gt; (en)",
            "\" onclick=\"alert(1)",
            "</script><!-- <script>",
            "'${7*7}[[${7*7}]]");
    assertThat(page.select("[onclick], b, main script")).isEmpty();
    assertThat(header(response, "Content-Security-Policy"))
        .startsWith("default-src 'none';")
        .doesNotContain("unsafe", "script-src");
  }

  @ParameterizedTest
  @CsvSource({
    "/doc/pagina/bedrijf, nl, Voorbeelddomein, Naar de inhoud",
    "/english/doc/pagina/bedrijf, en, Example, Skip to the content"
  })
  @DisplayName("AC-8.2, AC-8.3 the texts and the name of the domain are in its first language")
  void speaksLanguage(String path, String language, String tenant, String skip) {
    var response = http.browse(path);
    Document page = Jsoup.parse(response.body());

    assertThat(header(response, "Content-Language")).isEqualTo(language);
    assertThat(page.select("html").attr("lang")).isEqualTo(language);
    assertThat(page.select("header").text()).isEqualTo(tenant);
    assertThat(page.title()).endsWith(" - " + tenant);
    assertThat(page.select("body > a").first().text()).isEqualTo(skip);
  }

  @Test
  @DisplayName("AC-8.2 a label comes in the languages of the domain")
  void prefersLanguagesOfTenant() {
    Document page = page("/english/doc/pagina/bedrijf");

    assertThat(page.select("h1").text()).isEqualTo("Example company");
    assertThat(property(page, "operates").select("dd a").eachText()).contains("Four", "Treatment");
  }

  @Test
  @DisplayName("FR-5 the stylesheet and the icon come from the domain, and are kept for a year")
  void servesAssets() {
    Document page = page("/english/doc/pagina/bedrijf");

    for (Element link : page.select("link[rel=stylesheet], link[rel=icon]")) {
      assertThat(link.attr("href")).matches("/sub/assets/spiegel-[0-9a-f]{16}\\.(css|svg)");
      var file = http.get(link.attr("href").replace("/sub/", "/english/"), "Accept", "*/*");
      assertThat(file.statusCode()).isEqualTo(200);
      assertThat(header(file, "Content-Type")).matches("text/css|image/svg\\+xml");
      assertThat(header(file, "Cache-Control")).isEqualTo("max-age=31536000, public, immutable");
    }
    var other = http.get("/assets/spiegel-0000000000000000.css");
    assertThat(other.statusCode()).isEqualTo(404);
    assertThat(header(other, "Cache-Control")).isEqualTo("no-store");
    assertThat(http.send("POST", HOST, "/assets/x").statusCode()).isEqualTo(405);
  }

  private Document page(String path) {
    HttpResponse<String> response = http.browse(path);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return Jsoup.parse(response.body());
  }

  /** The part of a page for a property of the resource itself. */
  private static Element property(Document page, String name) {
    return page.select("main > dl > div").stream()
        .filter(property -> property.selectFirst("dt").text().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private static List<String> values(Document page, String property) {
    return property(page, property).select("> dd").eachText();
  }
}
