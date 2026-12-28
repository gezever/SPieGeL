package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/** A cache that is an aid: when the real one fails, it is as if nothing was stored. */
@Slf4j
final class ForgivingCache implements CachePort {

  /** The lifetime of what is valid for as long as its version is. */
  static final Duration NO_END = ChronoUnit.FOREVER.getDuration();

  private final CachePort cache;

  ForgivingCache(CachePort cache) {
    this.cache = Objects.requireNonNull(cache, "cache");
  }

  @Override
  public Optional<CacheEntry> find(CacheKey key) {
    try {
      return cache.find(key);
    } catch (RuntimeException e) {
      log.warn("The cache cannot be read", e);
      return Optional.empty();
    }
  }

  @Override
  public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
    try {
      cache.store(key, entry, lifetime);
    } catch (RuntimeException e) {
      log.warn("The cache cannot be written", e);
    }
  }
}
