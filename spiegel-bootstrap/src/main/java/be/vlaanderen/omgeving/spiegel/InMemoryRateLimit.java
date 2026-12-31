package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.TenantSettings.RateLimit;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Counts the requests in the memory of this node, up to its share of the limits (ADR 0022).
 *
 * <p>It works as a bucket that holds as many requests as the burst, and fills at the steady rate.
 * All that it keeps per client is the moment when the bucket is full again. An allowed request
 * moves that moment by the time in which one request is refilled.
 */
final class InMemoryRateLimit implements RateLimitPort {

  private static final long MINUTE = Duration.ofMinutes(1).toNanos();

  /** About 25 MB. Beyond it, the clients that are seen least are forgotten. */
  private static final long MAX_CLIENTS = 100_000;

  /** An address may be kept for minutes only (ADR 0018), also if the bucket is not full then. */
  private static final long MAX_KEPT = Duration.ofMinutes(10).toNanos();

  private final Map<Limited, Limit> limits = new HashMap<>();
  private final Ticker clock;

  /** The moments when the buckets are full, in the time of the clock. */
  private final Cache<Key, Long> full;

  /**
   * @param settings the settings of each tenant, by its name
   * @param nodes the number of nodes that share the limits
   * @param clock gives the time in nanoseconds, from any origin
   */
  InMemoryRateLimit(Map<String, TenantSettings> settings, int nodes, Ticker clock) {
    settings.forEach(
        (tenant, own) -> {
          limits.put(new Limited(tenant, Kind.DOCUMENT), Limit.of(own.documentRate(), nodes));
          limits.put(new Limited(tenant, Kind.REDIRECT), Limit.of(own.redirectRate(), nodes));
          limits.put(new Limited(tenant, Kind.SPARQL), Limit.of(own.sparqlRate(), nodes));
        });
    this.clock = clock;
    // A client whose bucket is full is as good as new, so it can be forgotten
    full =
        Caffeine.newBuilder()
            .maximumSize(MAX_CLIENTS)
            .ticker(clock)
            .expireAfter(
                Expiry.<Key, Long>writing(
                    (key, moment) ->
                        Duration.ofNanos(Math.clamp(moment - clock.read(), 0, MAX_KEPT))))
            .build();
  }

  private record Limited(String tenant, Kind kind) {}

  private record Key(String client, Limited limited) {}

  /**
   * The share of one node, in nanoseconds.
   *
   * @param interval the time in which one request is refilled
   * @param room how far away the moment of a full bucket may be for a request to be allowed
   */
  private record Limit(long interval, long room) {

    static Limit of(RateLimit limit, int nodes) {
      long interval = MINUTE / Math.max(1, limit.perMinute() / nodes);
      long burst = Math.max(1, limit.burst() / nodes);
      // Far below what a long can hold, because moments are compared by their difference
      return new Limit(interval, Math.min(burst - 1, Long.MAX_VALUE / 4 / interval) * interval);
    }
  }

  @Override
  public Optional<Duration> count(String client, String tenant, Kind kind) {
    Limited limited = new Limited(tenant, kind);
    Limit limit = limits.get(limited);
    long[] wait = {0};
    full.asMap()
        .compute(
            new Key(client, limited),
            (key, known) -> {
              long now = clock.read();
              long moment = known == null || known - now < 0 ? now : known;
              wait[0] = moment - now - limit.room();
              return wait[0] > 0 ? moment : moment + limit.interval();
            });
    return wait[0] > 0 ? Optional.of(Duration.ofNanos(wait[0])) : Optional.empty();
  }

  /** The number of counters now, for tests. */
  long clientCount() {
    full.cleanUp();
    return full.estimatedSize();
  }
}
