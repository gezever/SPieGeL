package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.application.port.in.DescribedResource;
import be.vlaanderen.omgeving.spiegel.application.port.in.KnownDescription;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Hydra;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shared.JenaException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GetResourceServiceTest {

  private static final Node NODE = NodeFactory.createURI("https://example.org/a");
  private static final Profile PROFILE = new Profile("default");

  /** Here everybody has the public level. */
  private static final GetAccessLevelService LEVELS =
      new GetAccessLevelService(endpoint -> AccessRules.PUBLIC_ONLY);

  private static final String MEMBER = "https://example.org/ns/member";
  private static final ResourceList LIST =
      new ResourceList(MEMBER, "https://data.example.org/list", "https://data.example.org/page/");

  private final AtomicInteger fetches = new AtomicInteger();
  private final MapCache cache = new MapCache();
  private Version version = new Version("1", Optional.empty());

  private static class MapCache implements CachePort {

    final Map<CacheKey, CacheEntry> entries = new ConcurrentHashMap<>();

    @Override
    public Optional<CacheEntry> find(CacheKey key) {
      return Optional.ofNullable(entries.get(key));
    }

    @Override
    public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
      entries.put(key, entry);
    }
  }

  @Test
  @DisplayName("NFR-SEC-03 callers of one level share what is stored, whoever they are")
  void sharesWithinLevel() {
    GetResourceService service = service(cache);

    assertThat(describe(service, UserContext.of("one", Set.of("reader")), "1").fromCache())
        .isFalse();
    assertThat(describe(service, UserContext.of("two", Set.of()), "1").fromCache()).isTrue();
    assertThat(describe(service, UserContext.ANONYMOUS, "1").fromCache()).isTrue();
    assertThat(fetches).hasValue(1);
  }

  @Test
  @DisplayName("Reliability: when the cache fails, the description is fetched")
  void answersWithoutCache() {
    GetResourceService service =
        service(
            new CachePort() {
              @Override
              public Optional<CacheEntry> find(CacheKey key) {
                throw new IllegalStateException("cannot read");
              }

              @Override
              public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
                throw new IllegalStateException("cannot write");
              }
            });

    assertThat(describe(service, UserContext.ANONYMOUS, "1").description().complete()).isTrue();
    assertThat(describe(service, UserContext.ANONYMOUS, "1").fromCache()).isFalse();
  }

  @Test
  @DisplayName("ADR 0020 nobody can change or close a description")
  void returnsReadOnlyGraph() {
    Graph graph = describe(service(cache), UserContext.ANONYMOUS, "1").description().graph();
    int size = graph.size();
    List<Runnable> changes =
        List.of(
            () -> graph.add(NODE, NODE, NODE),
            () -> graph.delete(Triple.create(NODE, NODE, NODE)),
            () -> graph.remove(Node.ANY, Node.ANY, Node.ANY),
            graph::clear,
            () -> graph.getPrefixMapping().setNsPrefix("ex", "https://example.org/"));

    assertThat(changes)
        .allSatisfy(change -> assertThatThrownBy(change::run).isInstanceOf(JenaException.class));
    graph.close();
    assertThat(graph.isClosed()).isFalse();
    assertThat(graph.size()).isEqualTo(size).isEqualTo(3);
  }

  @Test
  @DisplayName("AC-2.6 whatever the timing, a description that is stored is fetched only once")
  void fetchesOnce() throws InterruptedException {
    AtomicInteger successes = new AtomicInteger();
    GetResourceService service =
        new GetResourceService(
            repository(
                () -> {
                  // The first two fetches of each resource fail
                  if (fetches.incrementAndGet() % 3 != 0) {
                    throw new SourceFailedException("a failure");
                  }
                  successes.incrementAndGet();
                  return Optional.of(description());
                }),
            cache,
            endpoint -> version,
            LEVELS);
    for (int resource = 0; resource < 500; resource++) {
      String id = String.valueOf(resource);
      List<Thread> requests = new ArrayList<>();
      for (int i = 0; i < 20; i++) {
        requests.add(
            Thread.startVirtualThread(
                () -> {
                  while (!isDescribed(service, id)) {
                    Thread.yield();
                  }
                }));
      }
      for (Thread request : requests) {
        request.join();
      }
    }

    assertThat(successes).hasValue(500);
    assertThat(fetches).hasValue(1_500);
  }

  @Test
  @DisplayName(
      "AC-1.3, AC-2.8 with a data version, a description has the version that it was asked under")
  void knowsVersionWithoutDescription() {
    GetResourceService service = service(cache);
    assertThat(known(service)).hasValueSatisfying(known -> assertVersion(known, "1", false));
    assertThat(fetches).hasValue(0);

    assertThat(describe(service, UserContext.ANONYMOUS, "1").version()).isEqualTo("1");
    assertThat(known(service)).hasValueSatisfying(known -> assertVersion(known, "1", true));

    version = new Version("2", Optional.empty());
    assertThat(known(service)).hasValueSatisfying(known -> assertVersion(known, "2", false));
  }

  @Test
  @DisplayName("AC-2.3 with a fixed lifetime, only a stored description has a version of its own")
  void knowsVersionOfStoredDescriptionOnly() {
    version = new Version("1", Optional.of(Duration.ofHours(1)));
    GetResourceService service = service(cache);
    assertThat(known(service)).isEmpty();

    String first = describe(service, UserContext.ANONYMOUS, "1").version();
    assertThat(known(service)).hasValueSatisfying(known -> assertVersion(known, first, true));

    cache.entries.clear();
    assertThat(known(service)).isEmpty();
    assertThat(describe(service, UserContext.ANONYMOUS, "1").version()).isNotEqualTo(first);
  }

  @Test
  @DisplayName("AC-1.7 there is no version of what is known not to exist")
  void knowsNoVersionOfNothing() {
    GetResourceService service =
        new GetResourceService(repository(Optional::empty), cache, endpoint -> version, LEVELS);

    assertThatThrownBy(() -> describe(service, UserContext.ANONYMOUS, "1"))
        .isInstanceOf(ResourceNotFoundException.class);

    assertThat(known(service)).isEmpty();
  }

  @Test
  @DisplayName("AC-1.2, AC-1.3 a page has its list, its members and the pages next to it")
  void linksPages() {
    Graph first = page(1, Set.of(MEMBER)).graph();
    assertThat(objects(first, LIST.uri(), Hydra.VIEW))
        .containsExactly("https://data.example.org/page/1");
    assertThat(objects(first, LIST.uri(), Hydra.MEMBER)).containsExactly("https://example.org/m");
    assertThat(objects(first, "https://data.example.org/id/1", MEMBER))
        .containsExactly("https://example.org/m");
    assertThat(objects(first, LIST.pageUri(1), Hydra.PREVIOUS)).isEmpty();
    assertThat(objects(first, LIST.pageUri(1), Hydra.NEXT)).containsExactly(LIST.pageUri(2));

    Graph last = page(3, Set.of()).graph();
    assertThat(objects(last, LIST.pageUri(3), Hydra.FIRST)).containsExactly(LIST.pageUri(1));
    assertThat(objects(last, LIST.pageUri(3), Hydra.PREVIOUS)).containsExactly(LIST.pageUri(2));
    assertThat(objects(last, LIST.pageUri(3), Hydra.NEXT)).isEmpty();
  }

  @Test
  @DisplayName("AC-4.1 a page is stored apart from the other pages and the description")
  void storesPages() {
    GetResourceService service = service(cache);
    describe(service, UserContext.ANONYMOUS, "1");

    for (int number : new int[] {1, 2, 1, 2}) {
      service.getPage(UserContext.ANONYMOUS, resource("1"), new ListPage(LIST, number));
    }

    assertThat(fetches).hasValue(3);
    assertThat(cache.entries).hasSize(3);
    assertThat(service.findKnownPage(UserContext.ANONYMOUS, resource("1"), new ListPage(LIST, 2)))
        .hasValueSatisfying(known -> assertVersion(known, "1", true));
  }

  @Test
  @DisplayName("AC-2.1, AC-2.2 a description links only to lists of which there is more")
  void linksToContinuedLists() {
    assertThat(described(Set.of(MEMBER)).find(Node.ANY, uri(Hydra.COLLECTION), Node.ANY).toList())
        .containsExactly(
            Triple.create(
                uri("https://data.example.org/id/1"), uri(Hydra.COLLECTION), uri(LIST.uri())));
    assertThat(described(Set.of()).contains(Node.ANY, uri(Hydra.COLLECTION), Node.ANY)).isFalse();
  }

  private Graph described(Set<String> continued) {
    GetResourceService service =
        new GetResourceService(
            repository(() -> Optional.of(new Description(description().graph(), true, continued))),
            new MapCache(),
            endpoint -> version,
            LEVELS);
    return describe(service, UserContext.ANONYMOUS, "1").description().graph();
  }

  private Description page(int number, Set<String> continued) {
    Graph graph = GraphMemFactory.createDefaultGraph();
    graph.add(uri("https://data.example.org/id/1"), uri(MEMBER), uri("https://example.org/m"));
    return new GetResourceService(
            repository(() -> Optional.of(new Description(graph, true, continued))),
            cache,
            endpoint -> version,
            LEVELS)
        .getPage(UserContext.ANONYMOUS, resource("1"), new ListPage(LIST, number))
        .description();
  }

  private static List<String> objects(Graph graph, String subject, String predicate) {
    return graph
        .find(uri(subject), uri(predicate), Node.ANY)
        .mapWith(triple -> triple.getObject().getURI())
        .toList();
  }

  private static Node uri(String uri) {
    return NodeFactory.createURI(uri);
  }

  private static void assertVersion(KnownDescription known, String version, boolean stored) {
    assertThat(known.version()).isEqualTo(version);
    assertThat(known.stored().isPresent()).isEqualTo(stored);
  }

  private static Optional<KnownDescription> known(GetResourceService service) {
    return service.findKnownDescription(UserContext.ANONYMOUS, resource("1"), PROFILE);
  }

  private static boolean isDescribed(GetResourceService service, String id) {
    try {
      describe(service, UserContext.ANONYMOUS, id);
      return true;
    } catch (SourceFailedException e) {
      return false;
    }
  }

  private GetResourceService service(CachePort cache) {
    return new GetResourceService(
        repository(
            () -> {
              fetches.incrementAndGet();
              return Optional.of(description());
            }),
        cache,
        endpoint -> version,
        LEVELS);
  }

  /** Answers every request for a description or a page with the same. */
  private static ResourceRepository repository(Supplier<Optional<Description>> answer) {
    return new ResourceRepository() {
      @Override
      public Optional<Description> findByResource(
          AccessLevel level, SpResource resource, Profile profile) {
        return answer.get();
      }

      @Override
      public Optional<Description> findPage(AccessLevel level, SpResource resource, ListPage page) {
        return answer.get();
      }
    };
  }

  private static Description description() {
    Graph graph = GraphMemFactory.createDefaultGraph();
    graph.add(NODE, NODE, NODE);
    return new Description(graph, true);
  }

  private static DescribedResource describe(
      GetResourceService service, UserContext caller, String id) {
    return service.getResourceDescription(caller, resource(id), PROFILE);
  }

  private static SpResource resource(String id) {
    return new SpResource(
        "https://data.example.org",
        "/id",
        id,
        "https://data.example.org/doc/" + id,
        Map.of(),
        "example.description",
        List.of(LIST));
  }
}
