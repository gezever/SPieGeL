package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.application.port.in.DescribedResource;
import be.vlaanderen.omgeving.spiegel.application.port.in.KnownDescription;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Profile;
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
  @DisplayName("NFR-SEC-03 a caller who is known neither fills nor uses the cache")
  void keepsKnownCallersOutOfCache() {
    GetResourceService service = service(cache);

    describe(service, UserContext.of("jan", Set.of("reader")), "1");
    describe(service, UserContext.of("jan", Set.of()), "1");
    assertThat(cache.entries).isEmpty();

    assertThat(describe(service, UserContext.ANONYMOUS, "1").fromCache()).isFalse();
    assertThat(describe(service, UserContext.ANONYMOUS, "1").fromCache()).isTrue();
    assertThat(describe(service, UserContext.of("jan", Set.of()), "1").fromCache()).isFalse();
    assertThat(fetches).hasValue(4);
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
            (caller, resource, profile) -> {
              // The first two fetches of each resource fail
              if (fetches.incrementAndGet() % 3 != 0) {
                throw new SourceFailedException("a failure");
              }
              successes.incrementAndGet();
              return Optional.of(description());
            },
            cache,
            endpoint -> version);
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
  @DisplayName("AC-1.7 there is no version of what is known not to exist, or for a known caller")
  void knowsNoVersionOfNothing() {
    GetResourceService service =
        new GetResourceService(
            (caller, resource, profile) -> Optional.empty(), cache, endpoint -> version);

    assertThatThrownBy(() -> describe(service, UserContext.ANONYMOUS, "1"))
        .isInstanceOf(ResourceNotFoundException.class);

    assertThat(known(service)).isEmpty();
    assertThat(
            service.findKnownDescription(
                UserContext.of("jan", Set.of()), resource("other"), PROFILE))
        .isEmpty();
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
        (caller, resource, profile) -> {
          fetches.incrementAndGet();
          return Optional.of(description());
        },
        cache,
        endpoint -> version);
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
        "example.description");
  }
}
