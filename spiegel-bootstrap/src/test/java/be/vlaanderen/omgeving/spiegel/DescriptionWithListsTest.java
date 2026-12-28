package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Lists.DEEL;
import static be.vlaanderen.omgeving.spiegel.Lists.DOC;
import static be.vlaanderen.omgeving.spiegel.Lists.EX;
import static be.vlaanderen.omgeving.spiegel.Lists.HYDRA;
import static be.vlaanderen.omgeving.spiegel.Lists.ID;
import static be.vlaanderen.omgeving.spiegel.Lists.LID;
import static be.vlaanderen.omgeving.spiegel.Lists.memberUri;
import static be.vlaanderen.omgeving.spiegel.Lists.model;
import static be.vlaanderen.omgeving.spiegel.Lists.values;
import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.SKOS;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Story 2 of feature 004, and the configuration of Story 5: descriptions with large properties. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:lists.yml")
class DescriptionWithListsTest {

  private static final String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteDescription";

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Lists.addTo(STORE.data());
    Lists.addHugeTo(STORE.data());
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

  @Test
  @DisplayName("AC-2.1, AC-5.1 a description holds the members of the first page and a link")
  void holdsFirstPage() {
    Model description = describe("/doc/collectie/groot");
    String list = DOC + "collectie/groot?_property=ex:lid";

    assertThat(values(description, ID + "collectie/groot", LID))
        .containsExactlyInAnyOrderElementsOf(members(1, 100));
    assertThat(description.getResource(memberUri(100)).listProperties().toList()).hasSize(5);
    assertThat(description.containsResource(description.createResource(memberUri(101)))).isFalse();
    assertThat(values(description, ID + "collectie/groot", HYDRA + "collection"))
        .containsExactly(list);
    Resource assertion =
        description
            .getResource(list)
            .getPropertyResourceValue(description.createProperty(HYDRA, "memberAssertion"));
    assertThat(assertion.getPropertyResourceValue(description.createProperty(HYDRA, "property")))
        .hasToString(LID);
    // Only a page lists the members once more
    assertThat(values(description, list, HYDRA + "member")).isEmpty();

    Model page = model(http.get("/doc/collectie/groot?_property=ex:lid", "Accept", "text/turtle"));
    assertThat(values(page, ID + "collectie/groot", LID))
        .containsExactlyInAnyOrderElementsOf(values(description, ID + "collectie/groot", LID));
  }

  @ParameterizedTest
  @CsvSource({"precies, ex:lid, 100", "enkel, ex:deel, 2"})
  @DisplayName("AC-2.2 with as many values as a page there is no link, but there is a list")
  void holdsAll(String name, String property, int size) {
    Model description = describe("/doc/collectie/" + name);

    String iri = property.replace("ex:", EX);
    assertThat(values(description, ID + "collectie/" + name, iri)).hasSize(size);
    assertThat(description.listStatements().toList())
        .noneMatch(statement -> statement.toString().contains(HYDRA));
    assertThat(http.get("/doc/collectie/" + name + "?_property=" + property).statusCode())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("AC-2.3 with 50,000 members a description is complete, and no answer is large")
  void staysBelowCeiling() {
    var response = http.get("/doc/collectie/reus", "Accept", "text/turtle");
    Model description = model(response);

    assertThat(values(description, ID + "collectie/reus", LID)).hasSize(100);
    assertThat(values(description, DOC + "collectie/reus", RDF.type.getURI()))
        .doesNotContain(INCOMPLETE);
    assertThat(response.headers().allValues("Link")).noneMatch(link -> link.contains(INCOMPLETE));
    assertThat(STORE.queries()).hasSize(2);
    int most = 0;
    for (String query : STORE.queries()) {
      try (var execution = QueryExecutionFactory.create(query, STORE.data())) {
        Model answer = execution.execConstruct();
        most = Math.max(most, values(answer, ID + "collectie/reus", LID).size());
      }
    }
    assertThat(most).isEqualTo(101);
  }

  @Test
  @DisplayName("AC-2.4, AC-2.5 texts, blank nodes and nested resources stay as they were")
  void pagesOnlyOwnLinks() {
    Model description = describe("/doc/collectie/gemengd");
    Resource resource = description.getResource(ID + "collectie/gemengd");
    Property part = description.createProperty(DEEL);
    List<RDFNode> parts = description.listObjectsOfProperty(resource, part).toList();

    assertThat(parts).filteredOn(RDFNode::isURIResource).hasSize(2);
    assertThat(parts).filteredOn(RDFNode::isLiteral).hasSize(2);
    Resource nested = parts.stream().filter(RDFNode::isAnon).findFirst().orElseThrow().asResource();
    assertThat(nested.getPropertyResourceValue(part)).hasToString(memberUri(7));

    Resource address = resource.getPropertyResourceValue(description.createProperty(EX, "adres"));
    assertThat(address.listProperties(part).toList()).hasSize(4);
    assertThat(description.contains(address, null, description.createResource(memberUri(4))))
        .isTrue();
    // Of a linked resource, a description has only labels
    assertThat(description.getResource(ID + "ander/1").listProperties().toList()).isEmpty();
    // The label of the member too many stays, because the blank node refers to it
    assertThat(description.getResource(memberUri(3)).hasProperty(RDFS.label)).isTrue();
  }

  @Test
  @DisplayName("AC-2.6 with queries of its own a description holds exactly what these return")
  void linksForOwnQueries() {
    String resource = ID + "collectie/veel";
    Model description = describe("/own/veel");

    assertThat(values(description, resource, DEEL)).hasSize(5);
    assertThat(values(description, resource, SKOS.member.getURI())).hasSize(4);
    assertThat(values(description, resource, LID)).isEmpty();
    assertThat(values(description, resource, HYDRA + "collection"))
        .containsExactlyInAnyOrder(
            "https://data.example.org/own/veel?_property=ex:deel",
            "https://data.example.org/own/veel?_property=skos:member");
    assertThat(STORE.requestCount()).isEqualTo(1);
    assertThat(http.get("/own/veel?_property=ex:lid").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("AC-2.7 each large property has its own first values, from one query for all")
  void holdsSeveralLists() {
    String resource = ID + "collectie/veel";
    Model description = describe("/doc/collectie/veel");

    assertThat(values(description, resource, LID)).hasSize(3);
    assertThat(values(description, resource, DEEL))
        .containsExactlyInAnyOrderElementsOf(members(1, 2));
    assertThat(values(description, resource, SKOS.member.getURI()))
        .containsExactlyInAnyOrderElementsOf(members(1, 3));
    assertThat(values(description, resource, HYDRA + "collection"))
        .containsExactlyInAnyOrder(
            DOC + "collectie/veel?_property=ex:deel", DOC + "collectie/veel?_property=skos:member");
    assertThat(STORE.requestCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-5.2 without large properties, the query and the description are as they were")
  void changesNothingWithoutLargeProperties() {
    Model description = describe("/none/veel");

    assertThat(values(description, ID + "collectie/veel", DEEL)).hasSize(5);
    assertThat(description.listStatements().toList())
        .noneMatch(statement -> statement.toString().contains(HYDRA));
    assertThat(STORE.queries())
        .containsExactly(
            DescriptionQueries.SHIPPED
                .getFirst()
                .replace("?resource", "<" + ID + "collectie/veel>"));
  }

  @ParameterizedTest
  @CsvSource({"/doc/collectie/niveau, 2, 3", "/other/niveau, 4, 4", "/none/niveau, 5, 4"})
  @DisplayName("AC-5.3 the large properties of an endpoint replace those of the defaults")
  void usesListOfEndpoint(String path, int parts, int skosMembers) {
    Model description = describe(path);

    assertThat(values(description, ID + "collectie/niveau", DEEL)).hasSize(parts);
    assertThat(values(description, ID + "collectie/niveau", SKOS.member.getURI()))
        .hasSize(skosMembers);
  }

  @Test
  @DisplayName("AC-5.3 the large properties of a domain replace those of the defaults")
  void usesListOfDomain() {
    String path = "/low/doc/collectie/veel?_property=";

    assertThat(http.get(path + "ex:deel").statusCode()).isEqualTo(200);
    assertThat(http.get(path + "skos:member").statusCode()).isEqualTo(404);
  }

  @Test
  @DisplayName("A description says so if the labels of the members alone reach the ceiling")
  void marksIncompleteDescription() {
    String document = "/low/doc/collectie/groot";
    var response = http.get(document, "Accept", "text/turtle");
    Model description = model(response);

    assertThat(values(description, DOC + "collectie/groot", RDF.type.getURI()))
        .containsExactly(INCOMPLETE);
    assertThat(response.headers().allValues("Link")).contains("<" + INCOMPLETE + ">; rel=\"type\"");
    // Members can be missing then, and the link too, but not the list
    assertThat(values(description, ID + "collectie/groot", LID)).hasSizeLessThanOrEqualTo(5);
    assertThat(http.get(document + "?_property=ex:lid").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("A resource with nothing but members of a list has a description")
  void describesListOnly() {
    assertThat(values(describe("/doc/collectie/kaal"), ID + "collectie/kaal", DEEL)).hasSize(1);
    assertThat(http.get("/doc/collectie/onbekend").statusCode()).isEqualTo(404);
  }

  @Test
  @DisplayName("AC-2.1 as JSON, the resource comes first, with the link and its members in order")
  void writesJson() {
    JsonNode graph =
        JsonMapper.shared().readTree(http.get("/doc/collectie/groot.json").body()).get("@graph");

    JsonNode resource = graph.get(0);
    assertThat(resource.get("id").stringValue()).isEqualTo(ID + "collectie/groot");
    assertThat(resource.at("/collection/0/id").stringValue())
        .isEqualTo(DOC + "collectie/groot?_property=ex:lid");
    assertThat(resource.get("ex:lid").valueStream().map(member -> member.get("id").stringValue()))
        .containsExactlyElementsOf(members(1, 100));
  }

  private Model describe(String path) {
    HttpResponse<String> response = http.get(path, "Accept", "text/turtle");
    assertThat(response.statusCode()).isEqualTo(200);
    return model(response);
  }

  private static List<String> members(int first, int last) {
    return IntStream.rangeClosed(first, last).mapToObj(Lists::memberUri).toList();
  }
}
