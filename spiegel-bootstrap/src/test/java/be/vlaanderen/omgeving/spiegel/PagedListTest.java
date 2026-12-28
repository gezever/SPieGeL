package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.Lists.DEEL;
import static be.vlaanderen.omgeving.spiegel.Lists.DOC;
import static be.vlaanderen.omgeving.spiegel.Lists.HYDRA;
import static be.vlaanderen.omgeving.spiegel.Lists.ID;
import static be.vlaanderen.omgeving.spiegel.Lists.LID;
import static be.vlaanderen.omgeving.spiegel.Lists.memberUri;
import static be.vlaanderen.omgeving.spiegel.Lists.model;
import static be.vlaanderen.omgeving.spiegel.Lists.values;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDF;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stories 1, 3 and 4 of feature 004, and the requests of Story 5: the pages of a list. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:lists.yml")
class PagedListTest {

  private static final String PARTS = "/doc/collectie/klein?_property=ex:deel";
  private static final String PARTS_URI = DOC + "collectie/klein?_property=ex:deel";
  private static final String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteDescription";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Lists.addTo(STORE.data());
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
    STORE.queries().clear();
  }

  @ParameterizedTest
  @CsvSource({"groot, 100 100 50", "rond, 100 100", "precies, 100"})
  @DisplayName("AC-1.1, AC-1.3, AC-1.4 following next gives every value once, and the data itself")
  void followsPages(String name, String sizes) {
    String resource = ID + "collectie/" + name;
    String list = DOC + "collectie/" + name + "?_property=ex:lid";
    List<String> members = new ArrayList<>();
    List<String> found = new ArrayList<>();
    Model merged = ModelFactory.createDefaultModel();
    String url = list;
    while (url != null) {
      Model page = model(http.get(path(url), "Accept", "text/turtle"));
      List<String> onPage = values(page, list, HYDRA + "member");
      found.add(String.valueOf(onPage.size()));
      members.addAll(onPage);
      merged.add(page);
      String view = values(page, list, HYDRA + "view").getFirst();
      List<String> next = values(page, view, HYDRA + "next");
      url = next.isEmpty() ? null : next.getFirst();
    }

    assertThat(String.join(" ", found)).isEqualTo(sizes);
    int count = members.size();
    assertThat(members)
        .containsExactlyInAnyOrderElementsOf(
            IntStream.rangeClosed(1, count).mapToObj(Lists::memberUri).toList());
    assertThat(values(merged, resource, LID)).containsExactlyInAnyOrderElementsOf(members);
  }

  @ParameterizedTest
  @CsvSource({"1, '', 2", "2, 1, 3", "3, 2, ''"})
  @DisplayName("AC-1.2 a page says what list it is of, and which pages are next to it")
  void describesPage(int number, String previous, String next) {
    Model page = model(http.get(PARTS + "&_page=" + number, "Accept", "text/turtle"));
    String uri = PARTS_URI + "&_page=" + number;

    Resource list = page.getResource(PARTS_URI);
    assertThat(list.hasProperty(RDF.type, page.createResource(HYDRA + "Collection"))).isTrue();
    Resource assertion =
        list.getPropertyResourceValue(page.createProperty(HYDRA, "memberAssertion"));
    assertThat(assertion.getPropertyResourceValue(page.createProperty(HYDRA, "subject")))
        .hasToString(ID + "collectie/klein");
    assertThat(assertion.getPropertyResourceValue(page.createProperty(HYDRA, "property")))
        .hasToString(DEEL);
    assertThat(values(page, PARTS_URI, HYDRA + "view")).containsExactly(uri);
    assertThat(values(page, uri, RDF.type.getURI()))
        .containsExactly(HYDRA + "PartialCollectionView");
    assertThat(values(page, uri, HYDRA + "first")).containsExactly(PARTS_URI + "&_page=1");
    assertThat(values(page, uri, HYDRA + "previous")).isEqualTo(pages(previous));
    assertThat(values(page, uri, HYDRA + "next")).isEqualTo(pages(next));
  }

  private static List<String> pages(String number) {
    return number.isEmpty() ? List.of() : List.of(PARTS_URI + "&_page=" + number);
  }

  @Test
  @DisplayName("AC-1.5 the list without a page number is its first page")
  void startsAtFirstPage() {
    var first = http.get(PARTS + "&_page=1", "Accept", "text/turtle");
    var list = http.get("/doc/collectie/klein?_property=ex%3Adeel", "Accept", "text/turtle");

    assertThat(model(list).isIsomorphicWith(model(first))).isTrue();
    assertThat(header(list, "ETag")).isEqualTo(header(first, "ETag"));
  }

  @Test
  @DisplayName("AC-1.6 the members are divided in the order of their IRIs")
  void dividesInOrder() {
    assertThat(members(PARTS + "&_page=2")).containsExactlyInAnyOrder(memberUri(3), memberUri(4));
    assertThat(members(PARTS + "&_page=3")).containsExactly(memberUri(5));
  }

  @Test
  @DisplayName("AC-1.8 a page has all labels and the types of its members, and nothing else")
  void hasLabels() {
    Model page = model(http.get(PARTS + "&_page=3", "Accept", "text/turtle"));

    Resource member = page.getResource(memberUri(5));
    assertThat(member.listProperties().toList()).hasSize(5);
    assertThat(page.listStatements(null, page.createProperty(Lists.EX, "note"), (String) null))
        .isExhausted();
    // The list, the page, one member and its labels
    assertThat(page.size()).isEqualTo(4 + 2 + 3 + 1 + 5);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        PARTS + "&_page=4",
        PARTS + "&_page=999999999",
        PARTS + "&_page=99999999999999999999",
        "/doc/collectie/klein?_property=ex:lid",
        "/doc/collectie/onbekend?_property=ex:lid",
        "/doc/collectie/klein?_property=ex:note",
        "/doc/collectie/klein?_property=https://example.org/ns/deel",
        "/none/klein?_property=ex:deel"
      })
  @DisplayName("AC-1.9, AC-5.7 what does not exist gives the same 404, whatever the reason")
  void hasNoSuchPage(String path) {
    var response = http.get(path);

    assertProblem(response, 404, "not-found");
    assertThat(response.body()).doesNotContain("detail");
    assertThat(header(response, "Cache-Control")).isEqualTo("max-age=300, public");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/doc/collectie/klein?_property=ex:note", "/none/klein?_property=ex:deel"})
  @DisplayName("AC-5.7 a property that is not declared causes no query")
  void asksNothingForOtherProperties(String path) {
    http.get(path);

    assertThat(STORE.requestCount()).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "_property=",
        "_property=ex:deel&_property=ex:lid",
        "_page=2",
        "_property=ex:deel&_page=0",
        "_property=ex:deel&_page=-1",
        "_property=ex:deel&_page=%2B1",
        "_property=ex:deel&_page=01",
        "_property=ex:deel&_page=1.0",
        "_property=ex:deel&_page=",
        "_property=ex:deel&_page=x",
        "_property=ex:note&_page=x",
        "_property=ex:deel&_page=1&_page=2",
      })
  @DisplayName("AC-5.8 parameters that are not valid give 400, without a query")
  void refusesParameters(String query) {
    assertProblem(http.get("/doc/collectie/klein?" + query), 400, "invalid-request");
    assertThat(STORE.requestCount()).isZero();
  }

  @Test
  @DisplayName("AC-1.10 the redirect keeps the list and the page")
  void redirects() {
    assertThat(header(http.get("/id/collectie/klein?_property=ex:deel&_page=2"), "Location"))
        .isEqualTo(PARTS_URI + "&_page=2");
  }

  @ParameterizedTest
  @CsvSource({
    "ttl, text/turtle",
    "jsonld, application/ld+json",
    "nt, application/n-triples",
    "rdf, application/rdf+xml",
    "rj, application/rdf+json"
  })
  @DisplayName("AC-3.1 a page has the same graph in each format, however it is asked for")
  void hasEveryFormat(String extension, String type) {
    Model expected = model(http.get(PARTS + "&_page=2", "Accept", "text/turtle"));
    String suffixed = "/doc/collectie/klein." + extension + "?_property=ex:deel&_page=2";

    for (HttpResponse<String> response :
        List.of(
            http.get(PARTS + "&_page=2", "Accept", type),
            http.get(PARTS + "&_page=2&_format=" + extension),
            http.get(suffixed))) {
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(header(response, "Content-Type")).startsWith(type);
      // JSON-LD for the web refers to a context on a host that does not exist
      if (!extension.equals("jsonld")) {
        assertThat(model(response).isIsomorphicWith(expected)).isTrue();
      }
    }
    if (extension.equals("jsonld")) {
      assertThat(model(http.get("/plain" + suffixed)).isIsomorphicWith(expected)).isTrue();
    }
  }

  @Test
  @DisplayName("AC-3.2, AC-3.3 as JSON, the list comes first and the resource second")
  void writesJson() {
    JsonNode graph = json(http.get("/doc/collectie/klein.json?_property=ex:deel&_page=2"));

    assertThat(graph.size()).isEqualTo(2);
    JsonNode list = graph.get(0);
    assertThat(list.get("id").stringValue()).isEqualTo(PARTS_URI);
    assertThat(list.get("type").toString()).isEqualTo("[\"Collection\"]");
    assertThat(list.get("member").valueStream().map(member -> member.get("id").stringValue()))
        .containsExactly(memberUri(3), memberUri(4));
    assertThat(list.at("/member/0/label/nl/0").stringValue()).isEqualTo("Dossier 3");
    assertThat(list.at("/member/0/type/0").stringValue()).isEqualTo("Dossier");
    assertThat(list.get("memberAssertion").toString())
        .isEqualToIgnoringWhitespace(
            """
            {"property": {"id": "https://example.org/ns/deel"},
             "subject": {"id": "https://data.example.org/id/collectie/klein"}}
            """);
    assertThat(list.at("/view/next/id").stringValue()).isEqualTo(PARTS_URI + "&_page=3");
    assertThat(list.at("/view/previous/id").stringValue()).isEqualTo(PARTS_URI + "&_page=1");
    JsonNode resource = graph.get(1);
    assertThat(resource.get("id").stringValue()).isEqualTo(ID + "collectie/klein");
    assertThat(resource.get("ex:deel").toString()).isEqualTo(list.get("member").toString());
  }

  @Test
  @DisplayName("AC-3.2 many members are in order, and next is not there on the last page")
  void ordersMembers() {
    JsonNode list = json(http.get("/doc/collectie/precies.json?_property=ex:lid")).get(0);

    assertThat(list.get("member").valueStream().map(member -> member.get("id").stringValue()))
        .containsExactlyElementsOf(
            IntStream.rangeClosed(1, 100).mapToObj(Lists::memberUri).toList());
    assertThat(list.get("view").has("next")).isFalse();
    assertThat(json(http.get("/doc/collectie/kaal.json?_property=ex:deel")).at("/0/member").size())
        .isEqualTo(1);
  }

  @Test
  @DisplayName("AC-3.4 without a context, the names have the prefix hydra")
  void writesJsonLdWithoutContext() {
    var response = http.get("/plain/doc/collectie/klein.jsonld?_property=ex:deel&_page=2");
    JsonNode document = JsonMapper.shared().readTree(response.body());

    assertThat(document.at("/@context/hydra/@id").stringValue()).isEqualTo(HYDRA);
    assertThat(document.at("/@graph/0/hydra:member").size()).isEqualTo(2);
    assertThat(document.at("/@graph/0/hydra:view/0/hydra:next/0/id").stringValue())
        .isEqualTo(PARTS_URI + "&_page=3");
    assertThat(document.at("/@graph/1/ex:deel").size()).isEqualTo(2);
  }

  @ParameterizedTest
  @CsvSource({
    "/doc/collectie/klein?_property=ex:deel&_page=2, '', ''",
    "/doc/collectie/klein.nt?_page=2&_property=ex:deel, .nt, ''",
    "/doc/collectie/klein?_format=nt&_property=ex%3Adeel&_page=2, '', &_format=nt",
  })
  @DisplayName("AC-3.5 the links to other pages keep the way in which the format was asked for")
  void linksOtherPages(String path, String suffix, String parameter) {
    String page = DOC + "collectie/klein" + suffix + "?_property=ex:deel&_page=%d" + parameter;

    assertThat(links(http.get(path)))
        .contains(
            "<" + page.formatted(1) + ">; rel=\"first\"",
            "<" + page.formatted(1) + ">; rel=\"prev\"",
            "<" + page.formatted(3) + ">; rel=\"next\"");
    assertThat(links(http.get(path.replace("_page=2", "_page=1"))))
        .noneMatch(link -> link.contains("rel=\"prev\""));
    assertThat(links(http.get(path.replace("_page=2", "_page=3"))))
        .noneMatch(link -> link.contains("rel=\"next\""));
  }

  @Test
  @DisplayName("AC-3.6 alternates and Content-Location lead to the same page")
  void linksFormats() {
    var response = http.get(PARTS + "&_page=2", "Accept", "text/turtle");
    String page = DOC + "collectie/klein.%s?_property=ex:deel&_page=2";

    assertThat(header(response, "Content-Location")).isEqualTo(page.formatted("ttl"));
    assertThat(header(response, "Vary")).contains("Accept");
    assertThat(links(response))
        .filteredOn(link -> link.contains("alternate"))
        .hasSize(7)
        .contains("<" + page.formatted("json") + ">; rel=\"alternate\"; type=\"application/json\"");
    var suffixed = http.get("/doc/collectie/klein.ttl?_property=ex:deel&_page=2");
    assertThat(header(suffixed, "Content-Location")).isNull();
    assertThat(suffixed.body()).isEqualTo(response.body());
  }

  @Test
  @DisplayName("AC-4.1, AC-4.4 a page is fetched once for all formats, also one that is not there")
  void storesPage() {
    // No other test asks for this resource, because the cache is shared
    http.get("/doc/collectie/bewaard.ttl?_property=ex:lid&_page=2");
    http.get("/doc/collectie/bewaard.json?_property=ex:lid&_page=2");
    assertThat(STORE.requestCount()).isEqualTo(1);

    assertThat(http.get("/doc/collectie/bewaard?_property=ex:lid&_page=7").statusCode())
        .isEqualTo(404);
    assertThat(http.get("/doc/collectie/bewaard?_property=ex:lid&_page=7").statusCode())
        .isEqualTo(404);
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-4.2 an entity tag holds for one page of one list, with GET and HEAD")
  void hasEntityTags() {
    List<String> paths =
        List.of(
            "/doc/collectie/veel.ttl",
            "/doc/collectie/veel.ttl?_property=ex:deel",
            "/doc/collectie/veel.ttl?_property=ex:deel&_page=2",
            "/doc/collectie/veel.ttl?_property=skos:member",
            "/doc/collectie/veel.nt?_property=skos:member");
    Set<String> tags = new HashSet<>();
    for (String path : paths) {
      var response = http.get(path);
      String tag = header(response, "ETag");
      tags.add(tag);
      for (String method : List.of("GET", "HEAD")) {
        var unchanged = http.send(method, Http.HOST, path, "If-None-Match", tag);
        assertThat(unchanged.statusCode()).isEqualTo(304);
        assertThat(unchanged.body()).isEmpty();
        assertThat(links(unchanged)).isEqualTo(links(response));
      }
    }

    assertThat(tags).hasSize(paths.size()).doesNotContainNull();
  }

  @Test
  @DisplayName("AC-4.3 a new version of the data gives another tag, and is fetched")
  void followsDataVersion() {
    String path = "/versioned" + PARTS;
    String tag = header(http.get(path), "ETag");
    assertThat(http.get(path, "If-None-Match", tag).statusCode()).isEqualTo(304);
    int queries = STORE.requestCount();

    STORE.setVersion("second");

    await().until(() -> http.get(path, "If-None-Match", tag).statusCode() == 200);
    assertThat(STORE.requestCount()).isGreaterThan(queries);
  }

  @Test
  @DisplayName("AC-4.5 requests for the same page at the same time cause one query")
  void fetchesOnce() {
    STORE.hold();
    List<CompletableFuture<HttpResponse<String>>> responses;
    try {
      responses =
          IntStream.range(0, 10)
              .mapToObj(
                  i ->
                      CompletableFuture.supplyAsync(
                          () -> http.get("/held/klein?_property=ex:deel"),
                          Thread::startVirtualThread))
              .toList();
      await().pollDelay(java.time.Duration.ofMillis(300)).until(() -> true);
    } finally {
      STORE.release();
    }

    assertThat(responses).allMatch(response -> response.join().statusCode() == 200);
    assertThat(STORE.requestCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-4.6 pages count for the limit of descriptions")
  void countsPages() {
    http.get("/limited/doc/collectie/klein");
    http.get("/limited" + PARTS);
    assertThat(http.get("/limited" + PARTS + "&_page=2").statusCode()).isEqualTo(200);

    assertProblem(http.get("/limited" + PARTS + "&_page=3"), 429, "rate-limited");
    assertProblem(http.get("/limited/doc/collectie/klein"), 429, "rate-limited");
  }

  @Test
  @DisplayName("AC-4.7 a data source that fails or is busy gives the same as for a description")
  void passesFailuresOn() {
    assertProblem(http.get("/failing/klein?_property=ex:deel"), 502, "source-error");
    assertProblem(http.get("/silent/klein?_property=ex:deel"), 504, "source-timeout");

    STORE.hold();
    try {
      var first =
          CompletableFuture.runAsync(
              () -> http.get("/full/klein?_property=ex:deel"), Thread::startVirtualThread);
      await()
          .untilAsserted(
              () ->
                  assertProblem(
                      http.get("/full/klein?_property=ex:deel&_page=2"), 503, "overloaded"));
      assertThat(first).isNotDone();
    } finally {
      STORE.release();
    }
  }

  @ParameterizedTest
  @CsvSource({"groot, ex:lid, 5, 2", "klein, ex:deel, 2, 1"})
  @DisplayName("AC-4.8 above the ceiling a page has all its members, and only labels are missing")
  void keepsMembersAboveCeiling(String name, String property, int size, int queries) {
    String list = DOC + "collectie/" + name + "?_property=" + property;
    var response = http.get("/low" + path(list), "Accept", "text/turtle");
    Model page = model(response);

    assertThat(values(page, list, HYDRA + "member"))
        .containsExactlyInAnyOrderElementsOf(
            IntStream.rangeClosed(1, size).mapToObj(Lists::memberUri).toList());
    assertThat(values(page, list + "&_page=1", HYDRA + "next")).containsExactly(list + "&_page=2");
    boolean complete = size * 6 <= 12;
    assertThat(values(page, list + "&_page=1", RDF.type.getURI()).contains(INCOMPLETE))
        .isEqualTo(!complete);
    assertThat(links(response).contains("<" + INCOMPLETE + ">; rel=\"type\"")).isEqualTo(!complete);
    assertThat(STORE.requestCount()).isEqualTo(queries);
    // 12 from the data, and those of the list
    assertThat(page.size()).isEqualTo(12 + 4 + 1 + size + 3 + (complete ? 0 : 1));
  }

  private List<String> members(String path) {
    return values(model(http.get(path, "Accept", "text/turtle")), PARTS_URI, HYDRA + "member");
  }

  private static JsonNode json(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    return JsonMapper.shared().readTree(response.body()).get("@graph");
  }

  private static List<String> links(HttpResponse<?> response) {
    return response.headers().allValues("Link");
  }

  private static String path(String url) {
    return url.substring("https://data.example.org".length());
  }
}
