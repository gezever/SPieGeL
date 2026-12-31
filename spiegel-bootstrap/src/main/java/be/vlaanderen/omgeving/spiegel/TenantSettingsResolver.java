package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.SpiegelProperties.DataVersion;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Defaults;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.LargeProperty;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Rate;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.RateLimit;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.RateLimits;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Settings;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.SparqlRateLimit;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Tenant;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Finds each setting of a tenant by itself: the tenant's own value, or else that of {@code
 * spiegel.defaults}, or else SPieGeL's own.
 */
final class TenantSettingsResolver {

  /** SPieGeL's own defaults. They are estimates, until there are measurements. */
  private static final Defaults BUILT_IN =
      new Defaults(
          10_000,
          10_000,
          Duration.ofMinutes(5),
          Duration.ofMinutes(10),
          new DataVersion(Duration.ofSeconds(60), null),
          new RateLimits(
              new RateLimit(600, 100), new RateLimit(1200, 200), new SparqlRateLimit(120, 30, 2)),
          100,
          Map.of(),
          List.of(),
          List.of("nl", "en"),
          null);

  private final Defaults shared;

  TenantSettingsResolver(Defaults shared) {
    this.shared = shared;
  }

  int maxTriples(Tenant tenant) {
    return find(tenant, Settings::maxTriples);
  }

  int maxResults(Tenant tenant) {
    return find(tenant, Settings::maxResults);
  }

  /** The number of queries that one client may have running at the same time, per node. */
  int maxConcurrent(Tenant tenant) {
    return find(
        tenant, settings -> rate(settings, RateLimits::sparql, SparqlRateLimit::concurrent));
  }

  /** For an answer that belongs to no tenant. */
  Duration sharedMaxAge() {
    return shared.maxAge() != null ? shared.maxAge() : BUILT_IN.maxAge();
  }

  Duration maxAge(Tenant tenant) {
    return find(tenant, Settings::maxAge);
  }

  int pageSize(Tenant tenant) {
    return find(tenant, Settings::pageSize);
  }

  /** The prefixes of the tenant and the shared ones. The tenant's own win. */
  Map<String, String> prefixes(Tenant tenant) {
    Map<String, String> prefixes = new TreeMap<>();
    Stream.of(shared, tenant)
        .map(Settings::prefixes)
        .filter(Objects::nonNull)
        .forEach(prefixes::putAll);
    return prefixes;
  }

  List<LargeProperty> largeProperties(Tenant tenant) {
    return find(tenant, Settings::largeProperties);
  }

  List<String> languages(Tenant tenant) {
    return find(tenant, Settings::languages);
  }

  /** Returns the query that reads the data version, or {@code null} if there is none. */
  String dataVersionQuery(Tenant tenant) {
    return find(tenant, settings -> dataVersion(settings, DataVersion::query));
  }

  /** Whether a tenant has a data version. A shared query needs a data source to send it to. */
  boolean hasDataVersion(Tenant tenant) {
    return dataVersionQuery(tenant) != null && tenant.defaultDataSource() != null;
  }

  /**
   * Finds the settings for the cache and the limits.
   *
   * @param defaultDataSource the default data source of the tenant, or {@code null} if it has none
   */
  TenantSettings resolve(Tenant tenant, SparqlEndpointConfiguration defaultDataSource) {
    Duration interval = find(tenant, settings -> dataVersion(settings, DataVersion::interval));
    return new TenantSettings(
        find(tenant, Settings::cacheLifetime),
        hasDataVersion(tenant)
            ? new TenantSettings.DataVersion(defaultDataSource, interval, dataVersionQuery(tenant))
            : null,
        rateLimit(tenant, RateLimits::document),
        rateLimit(tenant, RateLimits::redirect),
        rateLimit(tenant, RateLimits::sparql));
  }

  private TenantSettings.RateLimit rateLimit(
      Tenant tenant, Function<RateLimits, ? extends Rate> kind) {
    return new TenantSettings.RateLimit(
        find(tenant, settings -> rate(settings, kind, Rate::perMinute)),
        find(tenant, settings -> rate(settings, kind, Rate::burst)));
  }

  private <T> T find(Tenant tenant, Function<Settings, T> setting) {
    return Stream.of(tenant, shared, BUILT_IN)
        .map(setting)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);
  }

  private static <T> T dataVersion(Settings settings, Function<DataVersion, T> value) {
    return Optional.ofNullable(settings.dataVersion()).map(value).orElse(null);
  }

  private static <R extends Rate> Integer rate(
      Settings settings, Function<RateLimits, R> kind, Function<? super R, Integer> value) {
    return Optional.ofNullable(settings.rateLimits()).map(kind).<Integer>map(value).orElse(null);
  }
}
