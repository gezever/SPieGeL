package be.vlaanderen.omgeving.spiegel.application.port.out;

import java.time.Duration;
import java.util.Optional;

/**
 * Stores what data sources have answered. It decides nothing but what to forget when it is full;
 * the rules are in the core.
 */
public interface CachePort {

  /** Finds an entry, unless it was never stored, has been forgotten, or its lifetime is over. */
  Optional<CacheEntry> find(CacheKey key);

  /**
   * Stores an entry.
   *
   * @param lifetime how long the entry may be used
   */
  void store(CacheKey key, CacheEntry entry, Duration lifetime);
}
