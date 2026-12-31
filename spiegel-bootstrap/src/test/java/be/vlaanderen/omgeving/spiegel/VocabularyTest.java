package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFList;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.vocabulary.FOAF;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDFS;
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
import tools.jackson.databind.json.JsonMapper;

/** Feature 010: the document of a vocabulary describes all its terms. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:vocabulary.yml")
class VocabularyTest {

  private static final String BASE = "https://data.example.org";
  private static final String ONTOLOGY = BASE + "/id/ontology/model";
  private static final String TERM = BASE + "/ns/model#";
  private static final String EX = "https://example.org/ns/";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final Model DATA = RDFDataMgr.loadModel("vocabulary.ttl");

  static {
    STORE.data().add(DATA);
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
  @DisplayName("AC-1.1, AC-1.2 a document holds all about its terms, the ontology and itself")
  void describesVocabulary() {
    Model found = model(http.get("/ns/model"));

    for (String term : List.of("Installation", "Vehicle", "Source", "Old", "emits")) {
      assertSame(found, TERM + term);
    }
    assertSame(found.removeAll(null, FOAF.page, null), ONTOLOGY);
    assertSame(found.removeAll(null, FOAF.primaryTopic, null), BASE + "/ns/model");
  }

  @ParameterizedTest
  @ValueSource(strings = {"ttl", "nt", "jsonld", "rdf", "rj"})
  @DisplayName("AC-1.3 every format holds the same graph, and the terms have their own URIs")
  void isTheSameInEveryFormat(String format) {
    Model negotiated = model(http.get("/ns/model"));
    String type = Http.header(http.get("/ns/model." + format), "Content-Type");

    assertThat(model(http.get("/ns/model." + format)).isIsomorphicWith(negotiated)).isTrue();
    assertThat(model(http.get("/ns/model?_format=" + format)).isIsomorphicWith(negotiated))
        .isTrue();
    assertThat(model(http.get("/ns/model", "Accept", type)).isIsomorphicWith(negotiated)).isTrue();
    assertThat(negotiated.listSubjects().filterKeep(Resource::isURIResource).toList())
        .extracting(Resource::getURI)
        .noneMatch(uri -> uri.contains("." + format));
  }

  @Test
  @DisplayName("AC-1.4 a vocabulary whose name begins the same is another one")
  void keepsVocabulariesApart() {
    assertThat(subjects(model(http.get("/ns/model")))).noneMatch(uri -> uri.contains("model2"));
    assertThat(subjects(model(http.get("/ns/model2"))))
        .contains(BASE + "/ns/model2#Other")
        .noneMatch(uri -> uri.startsWith(TERM));
  }

  @Test
  @DisplayName("AC-1.5 the URI of the ontology leads to the same document")
  void redirectsOntology() {
    var response = http.get("/id/ontology/model");

    assertThat(response.statusCode()).isEqualTo(303);
    assertThat(header(response, "Location")).isEqualTo(BASE + "/ns/model");
  }

  @Test
  @DisplayName("AC-1.6 a withdrawn term is there, with its status and its successor")
  void keepsWithdrawnTerm() {
    Resource old = model(http.get("/ns/model")).getResource(TERM + "Old");

    assertThat(old.getProperty(OWL2.deprecated).getBoolean()).isTrue();
    assertThat(old.getPropertyResourceValue(DCTerms.isReplacedBy).getURI())
        .isEqualTo(TERM + "Installation");
  }

  @Test
  @DisplayName("AC-2.1, AC-2.2 a list is whole, also inside a restriction")
  void holdsDefinitions() {
    Model found = model(http.get("/ns/model"));

    assertThat(members(found.getResource(TERM + "Source"))).hasSize(4);
    Resource restriction = found.getResource(TERM + "emits").getPropertyResourceValue(RDFS.range);
    assertThat(members(restriction.getPropertyResourceValue(OWL2.onClass))).hasSize(2);
  }

  @Test
  @DisplayName("AC-2.3 a resource of others has its label, and nothing more")
  void labelsLinkedResources() {
    Resource thing = model(http.get("/ns/model")).getResource("https://other.example/ns#Thing");

    assertThat(thing.listProperties().toList())
        .singleElement()
        .satisfies(only -> assertThat(only.getPredicate()).isEqualTo(RDFS.label));
  }

  @Test
  @DisplayName("AC-2.4 a resource that is a fragment itself has its blank nodes once")
  void describesFragmentOnce() {
    Model found = model(http.get("/fragment/one"));

    assertThat(found.listStatements(null, found.createProperty(EX, "level"), (RDFNode) null))
        .toIterable()
        .hasSize(1);
    assertThat(subjects(found)).contains(BASE + "/fragment/one#A");
  }

  @Test
  @DisplayName("AC-2.5 in JSON-LD the ontology comes first, and then every term by itself")
  void keepsTermsApartInJsonLd() {
    var graph =
        JsonMapper.shared().readTree(http.get("/ns/model.jsonld").body()).get("@graph").values();

    assertThat(graph.stream().map(object -> object.get("id").asString()))
        .containsExactly(
            ONTOLOGY,
            TERM + "Installation",
            TERM + "Old",
            TERM + "Source",
            TERM + "Vehicle",
            TERM + "emits",
            "https://other.example/ns#Thing");
    // Without the setting, the ontology is the only object
    assertThat(JsonMapper.shared().readTree(http.get("/plain/model.jsonld").body()).get("@graph"))
        .hasSize(1);
  }

  @Test
  @DisplayName("AC-3.2 an ontology can have the URL of the document, and has no links to itself")
  void describesOntologyWithOwnDocument() {
    Model found = model(http.get("/self/one"));

    assertThat(subjects(found)).containsExactlyInAnyOrder(BASE + "/self/one", BASE + "/self/one#A");
    assertThat(found.contains(null, FOAF.page)).isFalse();
    assertThat(found.contains(null, FOAF.primaryTopic)).isFalse();
  }

  @Test
  @DisplayName("AC-3.3 a query of the domain's own gets the document, without a suffix")
  void fillsInDocument() {
    Model found = model(http.get("/own/model.ttl"));

    assertThat(
            found.contains(
                found.getResource(ONTOLOGY),
                found.createProperty(EX, "in"),
                found.getResource(BASE + "/own/model")))
        .isTrue();
    // And nothing of SPieGeL's own query
    assertThat(found.size()).isEqualTo(3);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"$document", "$resource", "a$document", "$document$resource", "$document-x"})
  @DisplayName("NFR-SEC-04 the name of a variable in a URL is part of that URL")
  void keepsVariableInUrl(String model) {
    STORE.queries().clear();

    assertProblem(http.get("/ns/" + model), 404, "not-found");
    assertThat(STORE.queries())
        .hasSize(3)
        .anyMatch(query -> query.contains("<" + BASE + "/id/ontology/" + model + ">"))
        .anyMatch(query -> query.contains("<" + BASE + "/ns/" + model + ">"))
        .noneMatch(query -> query.contains("<" + BASE + "/ns/<"));
    assertProblem(http.get("/own/" + model), 404, "not-found");
  }

  @Test
  @DisplayName("NFR-SEC-04 a query with ?document inside a text is not sent")
  void refusesDocumentInText() {
    STORE.queries().clear();

    assertProblem(http.get("/quoted/model"), 500, "internal-error");
    assertThat(STORE.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-3.4 without the setting, ?document is a variable like any other")
  void leavesVariable() {
    Model found = model(http.get("/variable/model"));

    assertSame(found.removeAll(null, FOAF.page, null), ONTOLOGY);
  }

  @Test
  @DisplayName("AC-3.6 without the setting, a description is about the resource, with one query")
  void leavesOtherEndpoints() {
    for (String path : List.of("/plain/model", "/said/model")) {
      STORE.queries().clear();
      Model found = model(http.get(path));

      assertThat(subjects(found)).noneMatch(uri -> uri.startsWith(TERM));
      assertThat(STORE.queries()).singleElement().asString().doesNotContain("isDefinedBy");
    }
  }

  @Test
  @DisplayName("Plan, choice 6: with default queries of the domain, SPieGeL still adds the terms")
  void addsTermsToReplacedQueries() {
    Model found = model(http.get("/replaced/ns/model"));

    assertThat(found.listSubjectsWithProperty(found.createProperty(EX, "own")).toList())
        .extracting(Resource::getURI)
        .containsExactlyInAnyOrder(ONTOLOGY, BASE + "/ns/model");
    assertSame(found, TERM + "Installation");
  }

  @Test
  @DisplayName("AC-4.1 a vocabulary that does not exist gives 404")
  void refusesUnknownVocabulary() {
    assertProblem(http.get("/ns/nothing"), 404, "not-found");
  }

  @Test
  @DisplayName("AC-4.2 terms without an ontology, or an ontology without terms, are described")
  void describesWhatThereIs() {
    assertThat(subjects(model(http.get("/ns/terms")))).contains(BASE + "/ns/terms#A");
    assertThat(subjects(model(http.get("/ns/empty")))).contains(BASE + "/id/ontology/empty");
  }

  @Test
  @DisplayName("AC-4.3 above the ceiling the document says so, and the ontology is there")
  void marksIncompleteVocabulary() {
    var response = http.get("/small/ns/model");

    assertThat(response.headers().allValues("Link"))
        .contains("<https://w3id.org/spiegel/ns#IncompleteDescription>; rel=\"type\"");
    assertSame(model(response).removeAll(null, FOAF.page, null), ONTOLOGY);
  }

  @ParameterizedTest
  @ValueSource(strings = {"isDefinedBy", "<" + ONTOLOGY + "> ?property"})
  @DisplayName("AC-4.4 one query that fails gives an error, and no part of the vocabulary")
  void failsAsAWhole(String part) {
    STORE.setScript(
        exchange ->
            STORE.runQuery(exchange, query -> query.contains(part) ? "not a query" : query));

    assertProblem(http.get("/failing/model"), 502, "source-error");
  }

  @Test
  @DisplayName("FR-3 the page can be in another application, and the data stays")
  void sendsPeopleElsewhere() {
    assertThat(header(http.browse("/viewed/ns/model"), "Location"))
        .isEqualTo("https://viewer.example.org/model");
    assertThat(subjects(model(http.get("/viewed/ns/model")))).contains(TERM + "Source");
  }

  @Test
  @DisplayName("FR-3 the resource of the endpoint has lists in pages, and its terms have not")
  void pagesOnlyTheResource() {
    Model found = model(http.get("/listed/ns/model"));
    var part = found.createProperty(EX, "part");

    assertThat(found.getResource(ONTOLOGY).listProperties(part).toList()).hasSize(2);
    assertThat(found.getResource(TERM + "Installation").listProperties(part).toList()).hasSize(5);
    assertThat(http.get("/listed/ns/model?_property=ex:part&_page=3").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("FR-3 a stored vocabulary is not fetched again, and has an entity tag")
  void storesVocabulary() {
    String tag = header(http.get("/ns/model"), "ETag");
    STORE.queries().clear();

    assertThat(http.get("/ns/model", "If-None-Match", tag).statusCode()).isEqualTo(304);
    assertThat(http.get("/ns/model").statusCode()).isEqualTo(200);
    assertThat(STORE.queries()).isEmpty();
  }

  private static List<RDFNode> members(Resource described) {
    return described.getPropertyResourceValue(OWL.unionOf).as(RDFList.class).asJavaList();
  }

  /** Checks that a resource has the same statements as in the data. */
  private static void assertSame(Model found, String uri) {
    assertThat(about(found, uri).isIsomorphicWith(about(DATA, uri)))
        .as("%s in%n%s", uri, about(found, uri))
        .isTrue();
  }

  private static Model about(Model model, String uri) {
    return ModelFactory.createDefaultModel()
        .add(ResourceFactory.createResource(uri).inModel(model).listProperties());
  }

  private static List<String> subjects(Model model) {
    return model
        .listSubjects()
        .filterKeep(Resource::isURIResource)
        .mapWith(Resource::getURI)
        .toList();
  }

  private static Model model(HttpResponse<String> response) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Model model = ModelFactory.createDefaultModel();
    String type = header(response, "Content-Type").replaceFirst(";.*", "");
    RDFParser.fromString(response.body(), RDFLanguages.contentTypeToLang(type)).parse(model);
    return model;
  }
}
