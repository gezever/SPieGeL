package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.model.Description;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import java.time.Duration;
import java.util.Iterator;
import java.util.Optional;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** Keeps the descriptions in the memory of this node, up to a number of triples. */
final class InMemoryCache implements CachePort {

  /** What an entry takes besides its triples, expressed in triples. */
  private static final int ENTRY = 5;

  /** The length of a text that takes about as much memory as a triple. */
  private static final int TEXT = 400;

  private final Cache<CacheKey, Value> values;

  /**
   * @param size the number of triples that the cache may hold. Entries without triples and long
   *     texts count as well, so that they cannot fill the memory unnoticed
   */
  InMemoryCache(long size) {
    values =
        Caffeine.newBuilder()
            .maximumWeight(size)
            .weigher(InMemoryCache::weigh)
            .expireAfter(Expiry.<CacheKey, Value>writing((key, value) -> value.lifetime()))
            .build();
  }

  private record Value(CacheEntry entry, Duration lifetime) {}

  @Override
  public Optional<CacheEntry> find(CacheKey key) {
    return Optional.ofNullable(values.getIfPresent(key)).map(Value::entry);
  }

  @Override
  public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
    values.put(key, new Value(entry, lifetime));
  }

  private static int weigh(CacheKey key, Value value) {
    // A client chooses the length of these, also for a resource that does not exist
    long weight = ENTRY + (key.resourceUri().length() + key.documentUri().length()) / TEXT;
    Optional<Description> description = value.entry().description();
    if (description.isPresent()) {
      Iterator<Triple> triples = description.get().graph().find();
      while (triples.hasNext()) {
        Node object = triples.next().getObject();
        weight += 1 + (object.isLiteral() ? object.getLiteralLexicalForm().length() / TEXT : 0);
      }
    }
    return (int) Math.min(weight, Integer.MAX_VALUE);
  }
}
