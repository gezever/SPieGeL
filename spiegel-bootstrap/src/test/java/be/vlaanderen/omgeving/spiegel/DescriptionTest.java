package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Problems.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFWriter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Story 2: get the description of a thing in RDF")
class DescriptionTest {

  private static final String DATA =
      Rdf.PREFIXES
          + """
          :42 a ex:Organisation ; dct:title "Forty-two"@en ; ex:size 3 ; ex:partner :7 ;
              ex:address [ ex:level 1 ; ex:country :be ;
                ex:next [ ex:level 2 ;
                  ex:next [ ex:level 3 ; ex:region :vl ;
                    ex:next [ ex:level 4 ; ex:deep :too-deep ] ] ] ] .
          ex:Organisation rdfs:label "Organisation" ; rdfs:comment "Not in a description" .
          :7 a ex:Partner ; rdfs:label "Seven" ; ex:secret "Not in a description" ; ex:partner :8 .
          :8 rdfs:label "Eight" .
          :be skos:prefLabel "Belgium" ; ex:population 11 .
          :vl dct:title "Flanders" .
          :too-deep rdfs:label "Not in a description" .
          :9 ex:partner :42 ; rdfs:label "Refers to 42" .
          :9 ex:refersTo :only-referred-to .
          <https://data.example.org/id/organisatie/a%20b> rdfs:label "Encoded" .
          <https://data.example.org/id/organisatie/a%2Fb> rdfs:label "Encoded slash" .
          <https://other.example/emissie/5#id> rdfs:label "Emission" .
          <https://data.example.org/eli/besluit/2026/1> rdfs:label "Decision" .
          """;

  private static StubStore store;
  private static RunningSpiegel spiegel;

  @BeforeAll
  static void start() {
    store = new StubStore(DATA);
    spiegel =
        RunningSpiegel.start(
            """
            spiegel:
              data-sources:
                store: { kind: sparql, url: "%s" }
              tenants:
                example:
                  base: https://data.example.org
                  default-data-source: store
                  endpoints:
                    description: { kind: document, path: "/doc/{concept}/{id}", resource: "{base}/id/{concept}/{id}" }
                    emissie: { kind: document, path: "/doc/emissie/{id}", resource: "https://other.example/emissie/{id}#id" }
                    eli: { kind: document, path: "/eli/{*path}", resource: "{base}/eli/{path}" }
                    incoming:
                      kind: document
                      path: /incoming/{id}
                      resource: "{base}/id/organisatie/{id}"
                      profiles:
                        full:
                          queries:
                            - "CONSTRUCT { ?s ?p ?resource } WHERE { ?s ?p ?resource }"
                            - "PREFIX ex: <https://example.org/ns/> CONSTRUCT { ?o ex:secret ?v } WHERE { ?resource ?p ?o . ?o ex:secret ?v }"
                            - "PREFIX ex: <https://example.org/ns/> CONSTRUCT { ?b ex:level ?l } WHERE { ?resource ex:address/ex:next/ex:next/ex:next ?b . ?b ex:level ?l }"
                    described:
                      kind: document
                      path: /described/{id}
                      resource: "{base}/id/organisatie/{id}"
                      profiles: { only: { queries: [ "DESCRIBE ?resource" ] } }
            """
                .formatted(store.url()));
  }

  @AfterAll
  static void stop() {
    spiegel.close();
    store.close();
  }

  @BeforeEach
  void reset() {
    store.reset();
  }

  @Test
  @DisplayName(
      "AC-2.1 to AC-2.5: the default profile gives the triples of the subject, blank nodes to three"
          + " levels, and the label and type of linked IRIs, with the links to the document")
  void defaultDescription() {
    var response = spiegel.get("/doc/organisatie/42", "Accept", "text/turtle");

    assertThat(response.statusCode()).isEqualTo(200);
    assertIsomorphic(
        Rdf.parse(response),
        Rdf.turtle(
            """
            :42 a ex:Organisation ; dct:title "Forty-two"@en ; ex:size 3 ; ex:partner :7 ;
                ex:address [ ex:level 1 ; ex:country :be ;
                  ex:next [ ex:level 2 ;
                    ex:next [ ex:level 3 ; ex:region :vl ; ex:next [] ] ] ] ;
                foaf:page doc:42 .
            doc:42 foaf:primaryTopic :42 .
            ex:Organisation rdfs:label "Organisation" .
            :7 a ex:Partner ; rdfs:label "Seven" .
            :be skos:prefLabel "Belgium" .
            :vl dct:title "Flanders" .
            """));
  }

  @Test
  @DisplayName("AC-2.6: a resource about which the queries return nothing is not found")
  void notFound() {
    assertProblem(spiegel.get("/doc/organisatie/999"), 404, "not-found");
    assertThat(store.queries()).hasSize(1);
  }

  @Test
  @DisplayName("AC-2.9: the resource's URI can have any shape and host, and a fragment")
  void anyResourceUri() {
    assertIsomorphic(
        Rdf.parse(spiegel.get("/doc/emissie/5.nt")),
        Rdf.turtle(
            """
            <https://other.example/emissie/5#id> rdfs:label "Emission" ;
                foaf:page <https://data.example.org/doc/emissie/5> .
            <https://data.example.org/doc/emissie/5>
                foaf:primaryTopic <https://other.example/emissie/5#id> .
            """));
  }

  @Test
  @DisplayName("AC-2.10: the subject is queried as it was encoded in the request")
  void keepsEncoding() {
    var response = spiegel.get("/doc/organisatie/a%20b");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(store.queries())
        .singleElement()
        .asString()
        .contains("<https://data.example.org/id/organisatie/a%20b>");
    assertThat(response.headers().firstValue("Content-Location"))
        .hasValue("https://data.example.org/doc/organisatie/a%20b.ttl");
    assertThat(spiegel.get("/doc/organisatie/a%2Fb").body()).contains("Encoded slash");
  }

  @Test
  @DisplayName("AC-2.11: a description is exactly what the queries return, plus the links")
  void ownQueriesDecide() {
    assertIsomorphic(
        Rdf.parse(spiegel.get("/incoming/42.nt")),
        Rdf.turtle(
            """
            :9 ex:partner :42 .
            :7 ex:secret "Not in a description" .
            [] ex:level 4 .
            :42 foaf:page <https://data.example.org/incoming/42> .
            <https://data.example.org/incoming/42> foaf:primaryTopic :42 .
            """));
    assertThat(store.queries()).hasSize(3);
  }

  @Test
  @DisplayName("AC-2.12: a resource that others only refer to can have a description")
  void onlyReferredTo() {
    assertThat(spiegel.get("/incoming/only-referred-to").statusCode()).isEqualTo(200);
    assertProblem(spiegel.get("/doc/organisatie/only-referred-to"), 404, "not-found");
  }

  @Test
  @DisplayName("FR-2: a DESCRIBE query describes a resource too")
  void describeQuery() {
    assertThat(spiegel.get("/described/7.ttl").body()).contains("Not in a description");
  }

  @Test
  @DisplayName("FR-URI-07: a document with the URI of its resource gets no links to itself")
  void documentIsResource() {
    assertIsomorphic(
        Rdf.parse(spiegel.get("/eli/besluit/2026/1.ttl")),
        Rdf.turtle("<https://data.example.org/eli/besluit/2026/1> rdfs:label \"Decision\" ."));
  }

  @Test
  @DisplayName("NFR-SEC-04: a value from the request cannot break out of its IRI")
  void bindsAsTerm() {
    spiegel.get("/doc/organisatie/x%3E%20%3Fp%20%3Fo%20.%20%7D%23");

    assertThat(store.queries())
        .singleElement()
        .asString()
        .contains("/organisatie/x%3E%20%3Fp%20%3Fo%20.%20%7D%23>")
        .doesNotContain("x>");
  }

  private static void assertIsomorphic(Graph actual, Graph expected) {
    assertThat(actual.isIsomorphicWith(expected))
        .as("expected:%n%s%nactual:%n%s", lines(expected), lines(actual))
        .isTrue();
  }

  private static String lines(Graph graph) {
    return RDFWriter.source(graph)
        .lang(Lang.NTRIPLES)
        .asString()
        .lines()
        .sorted()
        .collect(Collectors.joining("\n"));
  }
}
