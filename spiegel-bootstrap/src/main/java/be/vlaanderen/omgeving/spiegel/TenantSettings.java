package be.vlaanderen.omgeving.spiegel;

import java.time.Duration;

/**
 * The settings of a tenant for the cache and the limits, after the defaults have been applied.
 *
 * @param maxTriples the ceiling: the highest number of triples of a description
 * @param cacheLifetime how long a description is stored while there is no data version
 * @param dataVersion how to read the data version, or {@code null} for a tenant without one
 * @param documentRate the limit per client for document endpoints, over all nodes
 * @param redirectRate the limit per client for redirect endpoints, over all nodes
 */
record TenantSettings(
    int maxTriples,
    Duration cacheLifetime,
    DataVersion dataVersion,
    RateLimit documentRate,
    RateLimit redirectRate) {

  /**
   * How the data version is read from the tenant's default data source (ADR 0033).
   *
   * @param interval the time between two readings
   * @param query the {@code SELECT} query that returns it
   */
  public record DataVersion(Duration interval, String query) {}

  /**
   * A limit on the requests of one client.
   *
   * @param perMinute the steady number of requests per minute
   * @param burst the number of requests that may come at once
   */
  public record RateLimit(int perMinute, int burst) {}
}
