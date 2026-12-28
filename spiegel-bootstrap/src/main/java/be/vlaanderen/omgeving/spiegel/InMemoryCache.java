package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.model.Description;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.jena.graph.Graph;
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
      Graph graph = description.get().graph();
      weight += graph.getPrefixMapping().numPrefixes();
      // Triples share their terms, for example the subject, and each is in memory once
      Set<Node> counted = Collections.newSetFromMap(new IdentityHashMap<>());
      Iterator<Triple> triples = graph.find();
      while (triples.hasNext()) {
        Triple triple = triples.next();
        weight += 1;
        for (Node term : List.of(triple.getSubject(), triple.getPredicate(), triple.getObject())) {
          long text = textOf(term) / TEXT;
          if (text > 0 && counted.add(term)) {
            weight += text;
          }
        }
      }
    }
    return (int) Math.min(weight, Integer.MAX_VALUE);
  }

  /** The length of all text in a term. */
  private static long textOf(Node term) {
    if (term.isURI()) {
      return term.getURI().length();
    }
    if (term.isLiteral()) {
      return (long) term.getLiteralLexicalForm().length()
          + term.getLiteralDatatypeURI().length()
          + term.getLiteralLanguage().length();
    }
    if (term.isTripleTerm()) {
      Triple triple = term.getTriple();
      return textOf(triple.getSubject())
          + textOf(triple.getPredicate())
          + textOf(triple.getObject());
    }
    return 0;
  }
}
