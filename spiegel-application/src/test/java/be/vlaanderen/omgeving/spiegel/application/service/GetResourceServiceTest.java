package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceFailedException;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GetResourceServiceTest {

  private static final String FOAF = "http://xmlns.com/foaf/0.1/";
  private static final UserContext CALLER = new UserContext("anonymous", Set.of());
  private static final Profile PROFILE = new Profile("default");
  private static final Node THING = uri("https://data.example.org/id/organisatie/42");
  private static final Node DOCUMENT = uri("https://data.example.org/doc/organisatie/42");
  private static final Node LABEL = uri("http://www.w3.org/2000/01/rdf-schema#label");

  @Test
  @DisplayName("FR-URI-07: the description links the document and the resource, and keeps the rest")
  void addsLinks() {
    Graph found = graph();

    Graph description = describe(Optional.of(found), DOCUMENT);

    assertThat(description.size()).isEqualTo(3);
    assertThat(description.contains(THING, LABEL, NodeFactory.createLiteralString("x"))).isTrue();
    assertThat(description.contains(DOCUMENT, uri(FOAF + "primaryTopic"), THING)).isTrue();
    assertThat(description.contains(THING, uri(FOAF + "page"), DOCUMENT)).isTrue();
    assertThat(found.size()).as("the repository's graph is left alone").isEqualTo(1);
  }

  @Test
  @DisplayName("FR-URI-07: no links when the resource and its document have the same URI")
  void addsNoLinksToItself() {
    assertThat(describe(Optional.of(graph()), THING).size()).isEqualTo(1);
  }

  @Test
  @DisplayName("FR-URI-06: an empty description is not found")
  void emptyIsNotFound() {
    assertThatThrownBy(() -> describe(Optional.empty(), DOCUMENT))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> describe(Optional.of(GraphMemFactory.createDefaultGraph()), DOCUMENT))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  @DisplayName("A failure of the data source is passed on")
  void passesFailureOn() {
    ResourceRepository failing =
        (caller, resource, profile) -> {
          throw new DataSourceFailedException("failed");
        };

    assertThatThrownBy(
            () ->
                new GetResourceService(failing)
                    .getResourceDescription(CALLER, resource(DOCUMENT), PROFILE))
        .isInstanceOf(DataSourceFailedException.class);
  }

  private static Graph describe(Optional<Graph> found, Node document) {
    return new GetResourceService((caller, resource, profile) -> found)
        .getResourceDescription(CALLER, resource(document), PROFILE);
  }

  private static SpResource resource(Node document) {
    return new SpResource(
        "https://data.example.org",
        "/id/organisatie",
        "42",
        document.getURI(),
        false,
        Map.of(),
        "example/description");
  }

  private static Graph graph() {
    Graph graph = GraphMemFactory.createDefaultGraph();
    graph.add(THING, LABEL, NodeFactory.createLiteralString("x"));
    return graph;
  }

  private static Node uri(String uri) {
    return NodeFactory.createURI(uri);
  }
}
