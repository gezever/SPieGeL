package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.application.port.in.FoundLabels;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Story 2 of feature 005: the labels of properties from the data source. */
class GetLabelsServiceTest {

  private final List<Collection<String>> questions = new ArrayList<>();
  private final Map<CacheKey, CacheEntry> stored = new HashMap<>();
  private Version version = new Version("1", Optional.empty());
  private boolean failing;

  private final CachePort cache =
      new CachePort() {
        @Override
        public Optional<CacheEntry> find(CacheKey key) {
          return Optional.ofNullable(stored.get(key));
        }

        @Override
        public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
          stored.put(key, entry);
        }
      };

  @Test
  @DisplayName("AC-2.7 a term is asked for once, also if it has no label")
  void asksOnce() {
    assertThat(labels("a", "b", "unknown")).containsExactlyInAnyOrder("a", "b");
    assertThat(labels("b", "c", "unknown")).containsExactlyInAnyOrder("b", "c");
    assertThat(labels("a", "b", "c", "unknown")).containsExactlyInAnyOrder("a", "b", "c");

    assertThat(questions).containsExactly(List.of("a", "b", "unknown"), List.of("c"));
  }

  @Test
  @DisplayName("ADR 0020 under a new version of the data, it is asked for again")
  void asksAgainForNewVersion() {
    labels("a");
    version = new Version("2", Optional.empty());
    labels("a");

    assertThat(questions).hasSize(2);
  }

  @Test
  @DisplayName("AC-2.6 when the data source fails, there are the labels that are known")
  void keepsKnownLabels() {
    labels("a");
    failing = true;

    FoundLabels found = get(UserContext.ANONYMOUS, "a", "b");
    assertThat(texts(found.labels())).containsExactly("a");
    assertThat(found.complete()).isFalse();

    failing = false;
    assertThat(get(UserContext.ANONYMOUS, "a", "b").complete()).isTrue();
    assertThat(labels("a", "b")).containsExactlyInAnyOrder("a", "b");
  }

  @Test
  @DisplayName("NFR-SEC-03 callers of one level share what is stored, whoever they are")
  void sharesWithinLevel() {
    get(UserContext.of("one", Set.of()), "a");
    labels("a");
    get(UserContext.of("two", Set.of("reader")), "a");

    assertThat(questions).hasSize(1);
  }

  @Test
  @DisplayName("The same terms are left out every time, if there are too many")
  void boundsQuestion() {
    String[] many =
        IntStream.rangeClosed(0, GetLabelsUseCase.MAX_TERMS)
            .mapToObj(String::valueOf)
            .toArray(String[]::new);

    assertThat(labels(many)).hasSize(500).doesNotContain("500");
    assertThat(labels(many)).hasSize(500).doesNotContain("500");
    assertThat(questions).hasSize(1);
  }

  private List<String> labels(String... terms) {
    return texts(get(UserContext.ANONYMOUS, terms).labels());
  }

  private FoundLabels get(UserContext caller, String... terms) {
    return new GetLabelsService(
            this::answer,
            cache,
            endpoint -> version,
            new GetAccessLevelService(endpoint -> AccessRules.PUBLIC_ONLY))
        .getLabels(caller, "endpoint", new LinkedHashSet<>(List.of(terms)));
  }

  private Graph answer(AccessLevel level, String endpoint, Collection<String> terms) {
    if (failing) {
      throw new SourceTimeoutException("too late");
    }
    questions.add(List.copyOf(terms));
    Graph graph = GraphMemFactory.createDefaultGraph();
    terms.stream()
        .filter(term -> !term.equals("unknown"))
        .forEach(
            term ->
                graph.add(
                    NodeFactory.createURI(term),
                    NodeFactory.createURI("http://www.w3.org/2000/01/rdf-schema#label"),
                    NodeFactory.createLiteralString(term)));
    return graph;
  }

  private static List<String> texts(Graph labels) {
    return labels.stream().map(triple -> triple.getObject().getLiteralLexicalForm()).toList();
  }
}
