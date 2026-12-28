package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the cache keeps and forgets (feature 002, FR-1). */
class InMemoryCacheTest {

  private static final CacheEntry NOTHING = new CacheEntry(Optional.empty(), "1");
  private static final Duration LIFETIME = Duration.ofHours(1);

  @Test
  @DisplayName("AC-2.11 a million unknown resources do not fill the memory")
  void boundsEmptyEntries() {
    InMemoryCache cache = new InMemoryCache(5_000);

    store(cache, "", 1_000_000, NOTHING);

    assertHoldsAtMost(cache, "", 1_000_000, 1_000);
  }

  @Test
  @DisplayName("AC-2.11 unknown resources with long URIs count for more")
  void weighsUris() {
    InMemoryCache cache = new InMemoryCache(4_500);
    String longUri = "x".repeat(8_000);

    store(cache, longUri, 1_000, NOTHING);

    assertHoldsAtMost(cache, longUri, 1_000, 100);
  }

  @Test
  @DisplayName("AC-2.11 descriptions count by their triples, and by the length of their literals")
  void weighsTriplesAndLiterals() {
    InMemoryCache byTriples = new InMemoryCache(1_050);
    store(byTriples, "", 100, description(100, "short"));
    assertHoldsAtMost(byTriples, "", 100, 10);

    InMemoryCache byLength = new InMemoryCache(1_060);
    store(byLength, "", 100, description(1, "x".repeat(40_000)));
    assertHoldsAtMost(byLength, "", 100, 10);
  }

  @Test
  @DisplayName("AC-2.11 what is used stays, and what is not makes room")
  void keepsWhatIsUsed() {
    InMemoryCache cache = new InMemoryCache(5_000);
    CacheKey used = key("used", 0);
    cache.store(used, NOTHING, LIFETIME);

    for (int i = 0; i < 100_000; i++) {
      cache.store(key("", i), NOTHING, LIFETIME);
      if (i % 10 == 0) {
        assertThat(cache.find(used)).as("after %d others", i).isPresent();
      }
    }
  }

  @Test
  @DisplayName("AC-2.3 an entry is gone when its own lifetime is over")
  void forgetsAfterLifetime() {
    InMemoryCache cache = new InMemoryCache(5_000);
    cache.store(key("", 1), NOTHING, Duration.ofMillis(50));
    cache.store(key("", 2), NOTHING, LIFETIME);
    cache.store(key("", 3), NOTHING, Duration.ofSeconds(Long.MAX_VALUE));

    await().until(() -> cache.find(key("", 1)).isEmpty());
    assertThat(cache.find(key("", 2))).isPresent();
    assertThat(cache.find(key("", 3))).isPresent();
  }

  private static void store(InMemoryCache cache, String prefix, int count, CacheEntry entry) {
    for (int i = 0; i < count; i++) {
      cache.store(key(prefix, i), entry, LIFETIME);
    }
  }

  /** The cache makes room in the background, so this may take a moment. */
  private static void assertHoldsAtMost(InMemoryCache cache, String prefix, int count, int most) {
    await()
        .untilAsserted(
            () ->
                assertThat(
                        IntStream.range(0, count)
                            .filter(i -> cache.find(key(prefix, i)).isPresent())
                            .count())
                    .isBetween(1L, (long) most));
  }

  private static CacheKey key(String prefix, int number) {
    String uri = prefix + number;
    return new CacheKey("example.doc", uri, uri, "default", AccessLevel.PUBLIC, "");
  }

  private static CacheEntry description(int triples, String text) {
    Graph graph = GraphMemFactory.createDefaultGraph();
    for (int i = 0; i < triples; i++) {
      graph.add(
          NodeFactory.createURI("https://example.org/" + i),
          NodeFactory.createURI("https://example.org/ns/text"),
          NodeFactory.createLiteralString(text));
    }
    return new CacheEntry(Optional.of(new Description(graph, true)), "1");
  }
}
