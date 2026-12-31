package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.TenantSettings.DataVersion;
import be.vlaanderen.omgeving.spiegel.TenantSettings.RateLimit;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** Story 6 of feature 002: set the limits by configuration. */
@ExtendWith(OutputCaptureExtension.class)
class SettingsTest {

  @TempDir Path directory;

  @Test
  @DisplayName("AC-6.1 a configuration without the new settings gets the defaults")
  void defaults() throws IOException {
    ConfigurationMapper.Result configuration =
        configuration(
            """
            spiegel:
              data-sources:
                store: { kind: sparql, url: "http://127.0.0.1:1/sparql" }
              tenants:
                example: { base: "https://data.example.org", default-data-source: store }
            """);

    assertThat(configuration.nodes()).isEqualTo(1);
    assertThat(configuration.cacheSize()).isEqualTo(500_000);
    assertThat(configuration.dataSources())
        .singleElement()
        .satisfies(
            source ->
                assertThat(source.pool())
                    .isEqualTo(new PoolConfiguration(10, 50, Duration.ofSeconds(2))));
    assertThat(maxTriples(configuration, "example.description")).isEqualTo(10_000);
    assertThat(maxAge(configuration, "example")).isEqualTo(Duration.ofMinutes(5));
    assertThat(configuration.settings().get("example"))
        .isEqualTo(
            new TenantSettings(
                Duration.ofMinutes(10),
                null,
                new RateLimit(600, 100),
                new RateLimit(1200, 200),
                new RateLimit(120, 30)));
  }

  @Test
  @DisplayName("AC-6.2 a tenant's own value wins, value by value, from the shared defaults")
  void ownValuesWin() throws IOException {
    ConfigurationMapper.Result configuration =
        configuration(
            """
            spiegel:
              nodes: 3
              cache-size: 1000
              defaults:
                max-triples: 20000
                max-age: 1m
                data-version: { interval: 30s, query: "# shared" }
                rate-limits:
                  document: { per-minute: 60, burst: 10 }
              data-sources:
                store:
                  kind: sparql
                  url: "http://127.0.0.1:1/sparql"
                  pool: { size: 5, queue: 0 }
              tenants:
                shared:
                  base: https://shared.example
                  match: { host: shared.example }
                  default-data-source: store
                own:
                  base: https://own.example
                  match: { host: own.example }
                  default-data-source: store
                  max-triples: 100
                  max-age: 0s
                  cache-lifetime: 1h
                  data-version: { query: "# own" }
                  rate-limits:
                    document: { burst: 20 }
                    redirect: { per-minute: 5 }
                    sparql: { burst: 7 }
                redirects: # nothing to read a data version from
                  base: https://redirects.example
                  match: { host: redirects.example }
                  endpoints: { r: { kind: redirect, path: "/a", location: "/b" } }
            """);

    assertThat(configuration.nodes()).isEqualTo(3);
    assertThat(configuration.cacheSize()).isEqualTo(1000);
    assertThat(configuration.dataSources())
        .singleElement()
        .satisfies(
            source ->
                assertThat(source.pool())
                    .isEqualTo(new PoolConfiguration(5, 0, Duration.ofSeconds(2))));
    assertThat(maxTriples(configuration, "shared.description")).isEqualTo(20_000);
    assertThat(maxTriples(configuration, "own.description")).isEqualTo(100);
    assertThat(maxAge(configuration, "shared")).isEqualTo(Duration.ofMinutes(1));
    var store = configuration.dataSources().getFirst();
    assertThat(configuration.settings().get("shared"))
        .isEqualTo(
            new TenantSettings(
                Duration.ofMinutes(10),
                new DataVersion(store, Duration.ofSeconds(30), "# shared"),
                new RateLimit(60, 10),
                new RateLimit(1200, 200),
                new RateLimit(120, 30)));
    assertThat(maxAge(configuration, "own")).isEqualTo(Duration.ZERO);
    assertThat(configuration.settings().get("own"))
        .isEqualTo(
            new TenantSettings(
                Duration.ofHours(1),
                new DataVersion(store, Duration.ofSeconds(30), "# own"),
                new RateLimit(60, 20),
                new RateLimit(5, 200),
                new RateLimit(120, 7)));
    assertThat(configuration.settings().get("redirects").dataVersion()).isNull();
  }

  @Test
  @DisplayName("AC-6.3 every setting that cannot be used is named")
  void namesEveryViolation(CapturedOutput output) {
    assertThatThrownBy(
            () ->
                start(
                    """
                spiegel:
                  nodes: 0
                  cache-size: 0
                  defaults:
                    max-triples: 0
                    max-age: 300 # milliseconds, without a unit
                    cache-lifetime: -1m
                    data-version: { interval: 60 }
                    rate-limits: { redirect: { per-minute: 0 }, sparql: { concurrent: 0 } }
                  data-sources:
                    store:
                      kind: sparql
                      url: "http://127.0.0.1:1/sparql"
                      pool: { size: 0, queue: -1, max-wait: 0s }
                  tenants:
                    one:
                      base: https://one.example
                      match: { host: one.example }
                      default-data-source: store
                      max-triples: -5
                      max-age: -1s
                      cache-lifetime: 0s
                      data-version: { interval: 30s }
                      rate-limits: { document: { burst: 0 } }
                    two:
                      base: https://two.example
                      match: { host: two.example }
                      data-version: { query: " " }
                      endpoints: { r: { kind: redirect, path: "/a", location: "/b" } }
                    three:
                      base: https://three.example
                      match: { host: three.example }
                      default-data-source: missing
                      data-version: { query: "# version" }
                      endpoints: { r: { kind: redirect, path: "/a", location: "/b" } }
                """))
        .isInstanceOf(Exception.class);

    // What SPieGeL checks per value is shown as a property with a reason
    assertThat(output.toString().lines().filter(line -> line.startsWith("    Property: ")))
        .containsExactlyInAnyOrder(
            "    Property: spiegel.nodes",
            "    Property: spiegel.cacheSize",
            "    Property: spiegel.defaults.maxTriples",
            "    Property: spiegel.defaults.rateLimits.redirect.perMinute",
            "    Property: spiegel.defaults.rateLimits.sparql.concurrent",
            "    Property: spiegel.dataSources[store].pool.size",
            "    Property: spiegel.dataSources[store].pool.queue",
            "    Property: spiegel.tenants[one].maxTriples",
            "    Property: spiegel.tenants[one].rateLimits.document.burst");
    assertThat(output)
        .contains(
            "Reason: must be greater than zero",
            "Reason: must not be negative",
            "defaults: the max-age must be a whole number of seconds, and not negative",
            "defaults: the cache-lifetime must be at least 1 second",
            "defaults: the interval of the data-version must be at least 1 second",
            "data source 'store': the max-wait of its pool must be longer than zero",
            "tenant 'one': the max-age must be a whole number of seconds, and not negative",
            "tenant 'one': the cache-lifetime must be at least 1 second",
            "tenant 'one': the data-version needs a query",
            "tenant 'two': the query of the data-version must not be blank",
            "tenant 'two': the data-version needs a default-data-source, where it is read",
            "tenant 'three': the default-data-source 'missing', where the data-version is read,"
                + " is not configured");
  }

  private ConfigurationMapper.Result configuration(String yaml) throws IOException {
    try (var spiegel = start(yaml)) {
      return spiegel.getBean(ConfigurationMapper.Result.class);
    }
  }

  private ConfigurableApplicationContext start(String yaml) throws IOException {
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            "--server.port=0",
            "--logging.structured.format.console=",
            "--spring.config.additional-location=" + file.toUri());
  }

  private static int maxTriples(ConfigurationMapper.Result configuration, String endpoint) {
    return configuration.dataSources().getFirst().queries().get(endpoint).maxTriples();
  }

  private static Duration maxAge(ConfigurationMapper.Result configuration, String tenant) {
    return configuration.rest().tenants().stream()
        .filter(candidate -> candidate.name().equals(tenant))
        .map(TenantConfiguration::maxAge)
        .findFirst()
        .orElseThrow();
  }
}
