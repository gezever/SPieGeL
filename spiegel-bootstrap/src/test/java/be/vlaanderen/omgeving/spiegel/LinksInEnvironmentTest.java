package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.vocabulary.FOAF;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Feature 013: links that stay in the environment. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:links.yml")
class LinksInEnvironmentTest {

  private static final String DATA = "https://data.example.org/";
  private static final String HERE = "https://test.example.org/";
  private static final String PRODUCT = "/doc/product/5";
  private static final String LIST = PRODUCT + "?_property=ns:deel";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    RDFDataMgr.read(STORE.data(), "links.ttl");
    RDFDataMgr.read(STORE.data(), "vocabulary.ttl");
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
  @ValueSource(strings = {PRODUCT, LIST, "/related/6"})
  @DisplayName("AC-1.1, AC-1.3, AC-1.4, AC-2.1 only the links differ, and they show the IRI")
  void changesOnlyLinks(String path) {
    Document without = page("/without" + path);
    Document with = page("/with" + path);

    int changed = 0;
    for (Element link : without.select("a[href^=" + DATA + "]")) {
      assertThat(link.hasAttr("title")).isFalse();
      link.attr("title", link.attr("href"));
      link.attr("href", link.attr("href").replace(DATA, HERE));
      changed++;
    }
    assertThat(changed).isPositive();
    assertThat(normalised(with)).isEqualTo(normalised(without));
    assertThat(with.select("a[href^=" + DATA + "]")).isEmpty();
  }

  /** Jsoup keeps the order of attributes, and the one that the test adds comes last. */
  private static String normalised(Document page) {
    for (Element link : page.select("a[title]")) {
      String title = link.attr("title");
      link.removeAttr("title").attr("title", title);
    }
    return page.html();
  }

  @Test
  @DisplayName("AC-1.2 values, properties, classes, headings and members all stay here")
  void changesEveryKindOfLink() {
    Document page = page("/with" + PRODUCT);

    assertThat(page.select("dt a[href=" + HERE + "ns/maker]").attr("title"))
        .isEqualTo(DATA + "ns/maker");
    assertThat(page.select("dd a[href=" + HERE + "ns/Product]").text()).isEqualTo("Product");
    assertThat(page.select("main > dl > div > dd > a[href=" + HERE + "id/product/6]")).isNotEmpty();
    assertThat(page.select("dd li a[href=" + HERE + "id/product/6]")).hasSize(1);
    assertThat(page.select("dd dl a[href=" + HERE + "id/product/6]")).hasSize(1);
    assertThat(page("/with/related/6").select("h2 a").eachAttr("href"))
        .containsExactly(HERE + "id/product/5");
    assertThat(page.select("a[href^=https://data.example.org.other.example/]")).hasSize(1);
    assertThat(page("/with" + LIST).select("ul.members a").eachAttr("href"))
        .containsExactly(HERE + "id/product/6", HERE + "id/product/7");
  }

  @Test
  @DisplayName("AC-2.1 the page shows the IRI of the data, also of a resource without a label")
  void showsIri() {
    Document page = page("/with" + PRODUCT);

    assertThat(page.select("p.uri").text()).isEqualTo(DATA + "id/product/5");
    assertThat(page.select("a[href=" + HERE + "id/product/naamloos]").text())
        .isEqualTo(DATA + "id/product/naamloos");
  }

  @ParameterizedTest
  @ValueSource(strings = {"ttl", "rdf", "nt", "jsonld", "rj"})
  @DisplayName("AC-2.2, AC-3.3 the formats for data are the same, with the IRIs of the data")
  void leavesData(String suffix) {
    // A resource without blank nodes, which have another label in every answer
    HttpResponse<String> without = http.get("/without/doc/product/6." + suffix);
    HttpResponse<String> with = http.get("/with/doc/product/6." + suffix);

    assertThat(with.statusCode()).isEqualTo(200);
    assertThat(with.body()).isEqualTo(without.body()).contains(DATA);
    assertThat(header(with, "Link")).isEqualTo(header(without, "Link"));
  }

  @Test
  @DisplayName("AC-2.2 the results of a query are the same")
  void leavesResults() {
    String query = "/sparql?query=SELECT%20*%20%7B%3Fs%20%3Fp%20%3Fo%20FILTER%20isIRI(%3Fo)%7D";
    HttpResponse<String> with = query("/with" + query);

    assertThat(with.statusCode()).as(with.body()).isEqualTo(200);
    assertThat(with.body()).isEqualTo(query("/without" + query).body()).contains(DATA);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/ns/model", "/ns/terms", "/self/one"})
  @DisplayName("AC-1.5 the document of a vocabulary describes the same terms as in production")
  void describesVocabulary(String path) {
    Model production = withoutDocument(http.get("/production" + path));

    Model found = withoutDocument(http.get("/with" + path));

    assertThat(found.listSubjects().filterKeep(Resource::isURIResource).toList())
        .extracting(Resource::getURI)
        .anyMatch(uri -> uri.startsWith("https://data.example.org" + path + "#"));
    assertThat(found.isIsomorphicWith(production)).isTrue();
  }

  /** What the data says, and not where SPieGeL publishes it. */
  private static Model withoutDocument(HttpResponse<String> response) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Model model = ModelFactory.createDefaultModel();
    RDFParser.fromString(response.body(), Lang.TURTLE).parse(model);
    return model.removeAll(null, FOAF.page, null).removeAll(null, FOAF.primaryTopic, null);
  }

  @Test
  @DisplayName("AC-1.5 no term is hidden inside another in JSON-LD")
  void keepsTermsApart() {
    assertThat(identifiers("/with/ns/model.jsonld"))
        .contains(DATA + "ns/model#Installation", DATA + "ns/model#Old")
        .containsExactlyInAnyOrderElementsOf(identifiers("/production/ns/model.jsonld"));
  }

  /** The identifiers of the outermost resources, without those that only SPieGeL describes. */
  private List<String> identifiers(String path) {
    JsonNode document = JsonMapper.shared().readTree(http.get(path).body());
    return document
        .path("@graph")
        .valueStream()
        .map(node -> node.path("id").asString())
        .filter(uri -> uri.startsWith(DATA) && uri.contains("#"))
        .toList();
  }

  @Test
  @DisplayName("AC-1.5 a query of the configuration gets the URL that the document has in the data")
  void fillsInDocument() {
    assertThat(http.get("/with/own/model.nt").body())
        .contains("<https://example.org/ns/in> <" + DATA + "own/model>");
  }

  @Test
  @DisplayName("AC-1.5, AC-1.1 a term on the page of a vocabulary links to this environment")
  void linksToTerms() {
    Document page = page("/with/ns/model");

    assertThat(page.select("h2 a").eachAttr("href"))
        .contains(HERE + "ns/model#Installation", HERE + "ns/model#emits");
  }

  private HttpResponse<String> query(String path) {
    return http.exchange("GET", HOST, path, "Accept", "text/csv");
  }

  private Document page(String path) {
    HttpResponse<String> response = http.browse(path);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return Jsoup.parse(response.body());
  }
}
