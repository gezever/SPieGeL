package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.SKOS;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * SPieGeL's query for the terms of a vocabulary, run by Jena, and compared with what a calculation
 * without SPARQL finds in the same data.
 */
class TermsQueryTest {

  private static final String DOCUMENT = "https://data.example.org/ns/model";
  private static final String ONTOLOGY = "https://data.example.org/id/ontology/model";

  private static final Set<String> CLASSES =
      Set.of(
          RDFS.Class.getURI(),
          RDFS.Datatype.getURI(),
          RDF.Property.getURI(),
          OWL.Class.getURI(),
          OWL.ObjectProperty.getURI(),
          OWL.DatatypeProperty.getURI(),
          OWL.AnnotationProperty.getURI(),
          "http://www.w3.org/ns/shacl#NodeShape",
          "http://www.w3.org/ns/shacl#PropertyShape");

  private static final String PREFIXES =
      """
      PREFIX : <https://data.example.org/ns/model#>
      PREFIX dct: <http://purl.org/dc/terms/>
      PREFIX owl: <http://www.w3.org/2002/07/owl#>
      PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX sh: <http://www.w3.org/ns/shacl#>
      PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
      """;

  @Test
  @DisplayName("FR-2 a term has rdfs:isDefinedBy or a class, and the URI of the document")
  void findsTerms() {
    Model data =
        turtle(
            """
            :Defined rdfs:isDefinedBy <https://data.example.org/id/ontology/model> .
            :InDocument rdfs:isDefinedBy <https://data.example.org/ns/model> .
            :a a rdfs:Class .     :b a rdfs:Datatype .         :c a rdf:Property .
            :d a owl:Class .      :e a owl:ObjectProperty .    :f a owl:DatatypeProperty .
            :g a sh:NodeShape .   :h a sh:PropertyShape .      :i a owl:AnnotationProperty .
            :Concept a skos:Concept .
            :Neither rdfs:label "neither" .
            :Elsewhere rdfs:isDefinedBy <https://data.example.org/id/ontology/other> .
            <https://data.example.org/ns/model2#Other> a owl:Class .
            <https://data.example.org/ns/model/Slash> a owl:Class ;
              rdfs:isDefinedBy <https://data.example.org/id/ontology/model> .
            [] a owl:Class ; rdfs:isDefinedBy <https://data.example.org/ns/model> .
            """);

    assertThat(run(data, ONTOLOGY).listSubjects().mapWith(Resource::getLocalName).toList())
        .containsExactlyInAnyOrder(
            "Defined", "InDocument", "a", "b", "c", "d", "e", "f", "g", "h", "i");
  }

  @Test
  @DisplayName("AC-2.1 a list is whole, whatever its length")
  void fetchesWholeLists() {
    StringBuilder members = new StringBuilder();
    for (int i = 0; i < 200; i++) {
      members.append(" :m").append(i);
    }
    Model data =
        turtle(
            """
            :Direct a owl:Class ; owl:unionOf (%1$s ) .
            :nested a owl:ObjectProperty ;
              rdfs:range [ a owl:Restriction ; owl:onClass [ owl:unionOf (%1$s ) ] ] .
            """
                .formatted(members));

    assertIsExpected(data, ONTOLOGY);
    assertThat(run(data, ONTOLOGY).listStatements(null, RDF.first, (RDFNode) null).toList())
        .hasSize(400);
  }

  @Test
  @DisplayName("AC-2.2 blank nodes are there to three levels, and a list with its members is one")
  void fetchesThreeLevels() {
    Model data =
        turtle(
            """
            :A a owl:Class ;
              rdfs:subClassOf ( [ :is 1 ; :has ( [ :is 2 ; :has [ :is 3 ; :has [ :is 4 ] ] ] ) ] ) .
            """);

    // The two lists count too, because a term refers to a list, and that to its members
    assertThat(numbers(run(data, ONTOLOGY))).containsExactlyInAnyOrder(1);
    assertIsExpected(data, ONTOLOGY);

    Model withoutLists =
        turtle(":A a owl:Class ; :has [ :is 1 ; :has [ :is 2 ; :has [ :is 3 ; :has [ :is 4 ]]]] .");
    assertThat(numbers(run(withoutLists, ONTOLOGY))).containsExactlyInAnyOrder(1, 2, 3);
    assertIsExpected(withoutLists, ONTOLOGY);
  }

  @Test
  @DisplayName("AC-2.3 a linked resource outside the vocabulary has its labels and types")
  void fetchesLabels() {
    Model data =
        turtle(
            """
            :A a owl:Class ; rdfs:subClassOf <https://other.example/B> .
            <https://other.example/B> a owl:Class ; rdfs:label "B" ; skos:prefLabel "b" ;
              dct:title "The B" ; rdfs:comment "not this" .
            """);

    assertIsExpected(data, ONTOLOGY);
    assertThat(run(data, ONTOLOGY).listStatements().toList()).hasSize(6);
  }

  @Test
  @DisplayName("AC-2.4 the resource of the endpoint is left out, because it has its own query")
  void leavesOutResource() {
    Model data = turtle(":A a owl:Class . :Model a owl:Class ; :has [ :is 1 ] .");

    assertThat(run(data, DOCUMENT + "#Model").listSubjects().mapWith(Resource::getURI).toList())
        .containsExactly(DOCUMENT + "#A");
  }

  @Test
  @DisplayName("AC-4.1 there is nothing about a vocabulary that does not exist")
  void findsNothing() {
    assertThat(run(turtle("<https://data.example.org/ns/x#A> a owl:Class ."), ONTOLOGY).isEmpty())
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10})
  @DisplayName("Story 2: random definitions, with lists in lists and shared nodes, are the same")
  void fetchesRandomDefinitions(long seed) {
    Random random = new Random(seed);
    Model data = ModelFactory.createDefaultModel();
    List<Resource> shared = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      Resource term = data.createResource(DOCUMENT + "#T" + i);
      if (i % 5 != 4) {
        term.addProperty(RDF.type, i % 2 == 0 ? OWL.Class : OWL.ObjectProperty);
      }
      if (i % 5 != 3) {
        term.addProperty(RDFS.isDefinedBy, data.createResource(i % 3 == 0 ? DOCUMENT : ONTOLOGY));
      }
      term.addProperty(RDFS.label, "T" + i, "en");
      if (random.nextInt(4) > 0) {
        term.addProperty(RDFS.subClassOf, definition(data, random, shared, 5));
      }
    }

    assertIsExpected(data, ONTOLOGY);
  }

  private static Resource definition(Model data, Random random, List<Resource> shared, int depth) {
    if (depth == 0 || random.nextInt(3) == 0) {
      return data.createResource(DOCUMENT + "#T" + random.nextInt(40));
    }
    if (!shared.isEmpty() && random.nextInt(8) == 0) {
      return shared.get(random.nextInt(shared.size()));
    }
    Resource node = data.createResource(OWL.Class);
    if (random.nextBoolean()) {
      List<RDFNode> members = new ArrayList<>();
      for (int i = random.nextInt(4); i >= 0; i--) {
        members.add(definition(data, random, shared, depth - 1));
      }
      node.addProperty(OWL.unionOf, data.createList(members.iterator()));
    } else {
      node.addProperty(OWL.complementOf, definition(data, random, shared, depth - 1));
    }
    if (random.nextInt(5) == 0) {
      shared.add(node);
    }
    return node;
  }

  private static void assertIsExpected(Model data, String resource) {
    Model found = run(data, resource);
    Model expected = expected(data, resource);

    assertThat(found.size()).isEqualTo(expected.size());
    assertThat(found.isIsomorphicWith(expected)).isTrue();
  }

  /** What the specification asks for, without SPARQL. */
  private static Model expected(Model data, String resource) {
    Model result = ModelFactory.createDefaultModel();
    Set<Resource> level = new HashSet<>();
    data.listSubjects()
        .filterKeep(Resource::isURIResource)
        .filterKeep(term -> term.getURI().startsWith(DOCUMENT + "#"))
        .filterDrop(term -> term.getURI().equals(resource))
        .filterKeep(TermsQueryTest::isTerm)
        .forEach(level::add);
    level.forEach(term -> result.add(term.listProperties()));
    for (int depth = 1; depth <= 3; depth++) {
      Set<Resource> next = new HashSet<>();
      for (Resource node : level) {
        for (Statement statement : node.listProperties().toList()) {
          if (statement.getObject().isAnon() && !statement.getPredicate().equals(RDF.rest)) {
            RDFNode cell = statement.getObject();
            while (cell != null && cell.isAnon()) {
              next.add(cell.asResource());
              Statement rest = cell.asResource().getProperty(RDF.rest);
              cell = rest == null ? null : rest.getObject();
            }
          }
        }
      }
      next.forEach(node -> result.add(node.listProperties()));
      level = next;
    }
    for (RDFNode value : result.listObjects().toList()) {
      if (value.isURIResource()) {
        for (var property : List.of(RDFS.label, SKOS.prefLabel, DCTerms.title, RDF.type)) {
          result.add(data.listStatements(value.asResource(), property, (RDFNode) null));
        }
      }
    }
    return result;
  }

  private static boolean isTerm(Resource resource) {
    return resource
            .listProperties(RDF.type)
            .filterKeep(type -> type.getObject().isURIResource())
            .filterKeep(type -> CLASSES.contains(type.getResource().getURI()))
            .hasNext()
        || resource
            .listProperties(RDFS.isDefinedBy)
            .filterKeep(by -> Set.of(DOCUMENT, ONTOLOGY).contains(by.getObject().toString()))
            .hasNext();
  }

  private static List<Integer> numbers(Model model) {
    return model
        .listObjectsOfProperty(model.createProperty(DOCUMENT + "#is"))
        .mapWith(number -> number.asLiteral().getInt())
        .toList();
  }

  private static Model run(Model data, String resource) {
    String query =
        SparqlEndpointRepository.fillIn(DescriptionQueries.SHIPPED_FOR_TERMS, resource, DOCUMENT);
    try (QueryExecution execution = QueryExecutionFactory.create(query, data)) {
      return execution.execConstruct();
    }
  }

  private static Model turtle(String body) {
    Model model = ModelFactory.createDefaultModel();
    RDFParser.fromString(PREFIXES + body, Lang.TURTLE).parse(model);
    return model;
  }
}
