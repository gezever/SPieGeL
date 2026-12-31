package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.Fragments;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepository;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** How the queries for a vocabulary share the ceiling, whichever of them is the slowest. */
class VocabularyRepositoryTest {

  private static final String BASE = "https://data.example.org";
  private static final String ONTOLOGY = BASE + "/id/ontology/model";
  private static final String DOCUMENT = BASE + "/ns/model";

  /** The ontology has 6 triples, the document 1 and every term 3. */
  private static final int OF_ONTOLOGY = 7;

  private static final int TERMS = 20;
  private static final int ALL = OF_ONTOLOGY + 3 * TERMS;

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  static {
    Resource ontology = STORE.data().createResource(ONTOLOGY, OWL.Ontology);
    for (int i = 0; i < 5; i++) {
      ontology.addProperty(RDFS.comment, "Comment " + i);
    }
    STORE.data().createResource(DOCUMENT).addProperty(RDFS.comment, "The document");
    for (int i = 0; i < TERMS; i++) {
      STORE
          .data()
          .createResource(DOCUMENT + "#T" + i, RDFS.Class)
          .addProperty(RDFS.label, "T" + i)
          .addProperty(RDFS.comment, "Term " + i);
    }
  }

  @ParameterizedTest
  @CsvSource({"ontology", "document", "terms", "none"})
  @DisplayName("AC-4.3 above the ceiling the ontology is there, whichever query is the slowest")
  void keepsOntology(String slowest) {
    delay(slowest);

    Description description = describe(ONTOLOGY, 30).orElseThrow();

    assertThat(description.complete()).isFalse();
    assertThat(description.graph().size()).isEqualTo(30);
    assertThat(count(description, ONTOLOGY)).isEqualTo(6);
    assertThat(count(description, DOCUMENT)).isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource({"ontology", "document", "terms", "none"})
  @DisplayName("AC-4.3 an ontology above the ceiling leaves no room for terms")
  void stopsAtOntology(String slowest) {
    delay(slowest);

    Description description = describe(ONTOLOGY, 4).orElseThrow();

    assertThat(description.complete()).isFalse();
    assertThat(description.graph().size()).isEqualTo(4);
    assertThat(count(description, ONTOLOGY) + count(description, DOCUMENT)).isEqualTo(4);
  }

  @ParameterizedTest
  @ValueSource(ints = {ALL, ALL + 1})
  @DisplayName("AC-4.3 a vocabulary with as many triples as the ceiling is complete")
  void fitsExactly(int ceiling) {
    delay("none");

    Description description = describe(ONTOLOGY, ceiling).orElseThrow();

    assertThat(description.complete()).isTrue();
    assertThat(description.graph().size()).isEqualTo(ALL);
  }

  @Test
  @DisplayName("AC-4.3 one triple above the ceiling makes a vocabulary incomplete")
  void overflowsByOne() {
    delay("none");

    Description description = describe(ONTOLOGY, ALL - 1).orElseThrow();

    assertThat(description.complete()).isFalse();
    assertThat(description.graph().size()).isEqualTo(ALL - 1);
  }

  @ParameterizedTest
  @CsvSource({"ontology", "document", "terms"})
  @DisplayName("AC-4.4 a query that fails gives an error, and not a part of the vocabulary")
  void failsAsAWhole(String failing) {
    STORE.setScript(
        exchange ->
            STORE.runQuery(exchange, query -> of(failing).test(query) ? "not a query" : query));

    assertThatThrownBy(() -> describe(ONTOLOGY, 1_000)).isInstanceOf(SourceFailedException.class);
  }

  @Test
  @DisplayName("AC-3.2 an ontology with the URL of the document takes two queries")
  void asksOnceForSameUri() {
    delay("none");
    STORE.queries().clear();

    Description description = describe(DOCUMENT, 1_000).orElseThrow();

    assertThat(STORE.queries()).hasSize(2);
    assertThat(description.graph().size()).isEqualTo(1 + 3 * TERMS);
  }

  private static int count(Description description, String subject) {
    return description
        .graph()
        .find(NodeFactory.createURI(subject), Node.ANY, Node.ANY)
        .toList()
        .size();
  }

  private static void delay(String slowest) {
    STORE.setScript(
        exchange ->
            STORE.runQuery(
                exchange,
                query -> {
                  if (of(slowest).test(query)) {
                    sleep();
                  }
                  return query;
                }));
  }

  private static Predicate<String> of(String name) {
    return switch (name) {
      case "terms" -> query -> query.contains("rdfs:isDefinedBy");
      case "ontology" ->
          query -> !query.contains("rdfs:isDefinedBy") && query.contains("<" + ONTOLOGY + ">");
      case "document" ->
          query -> !query.contains("rdfs:isDefinedBy") && query.contains("<" + DOCUMENT + ">");
      default -> query -> false;
    };
  }

  private static void sleep() {
    try {
      Thread.sleep(200);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static Optional<Description> describe(String resource, int ceiling) {
    var pool = new PoolConfiguration(5, 0, Duration.ofSeconds(1));
    var queries =
        new DescriptionQueries(
            Map.of("default", DescriptionQueries.SHIPPED),
            true,
            Fragments.DEFAULT_QUERY,
            ceiling,
            List.of());
    var repository =
        new SparqlEndpointRepository(
            new SparqlEndpointConfiguration(
                "store",
                URI.create(STORE.base() + "/scripted"),
                Duration.ofSeconds(5),
                pool,
                null,
                Map.of("example.vocabulary", queries),
                pool,
                Map.of()));
    int lastSlash = resource.lastIndexOf('/');
    return repository.findByResource(
        UserContext.ANONYMOUS,
        new SpResource(
            BASE,
            resource.substring(BASE.length(), lastSlash),
            resource.substring(lastSlash + 1),
            DOCUMENT,
            Map.of(),
            "example.vocabulary",
            List.of()),
        new Profile("default"));
  }
}
