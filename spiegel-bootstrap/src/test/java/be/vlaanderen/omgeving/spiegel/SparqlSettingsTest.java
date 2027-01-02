package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.CallerQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Story 6 of feature 008: switch a SPARQL endpoint on. */
class SparqlSettingsTest {

  private static final String START =
      """
      spiegel:
        defaults:
          prefixes: { ex: "https://example.org/ns/" }
        data-sources:
          store: { kind: sparql, url: "http://localhost:1/sparql" }
          public-store:
            kind: sparql
            url: http://localhost:2/sparql
            query-pool: { size: 2, queue: 0, max-wait: 5s }
        tenants:
          example:
            base: https://data.example.org
            default-data-source: store
      """;

  @Test
  @DisplayName("AC-6.1, AC-6.2 an endpoint has its own data source, or the default one")
  void findsDataSources() throws IOException {
    ConfigurationMapper.Result result =
        map(
            """
                  max-results: 50
                  prefixes: { own: "urn:own:" }
                  endpoints:
                    one: { kind: sparql, path: /sparql }
                    two: { kind: sparql, path: /open/sparql, data-source: public-store }
            """);

    assertThat(result.violations()).isEmpty();
    CallerQueries expected =
        new CallerQueries(Map.of("ex", "https://example.org/ns/", "own", "urn:own:"), 50);
    assertThat(source(result, "store").callerQueries())
        .containsOnly(Map.entry("example.one", expected));
    assertThat(source(result, "store").callerPool())
        .isEqualTo(new PoolConfiguration(4, 20, Duration.ofSeconds(2)));
    assertThat(source(result, "public-store").callerQueries())
        .containsOnly(Map.entry("example.two", expected));
    assertThat(source(result, "public-store").callerPool())
        .isEqualTo(new PoolConfiguration(2, 0, Duration.ofSeconds(5)));
    assertThat(result.rest().tenants().getFirst().endpoints())
        .hasSize(2)
        .hasOnlyElementsOfType(EndpointConfiguration.Sparql.class);
  }

  @Test
  @DisplayName("AC-6.3 a domain that configures no endpoints has none for SPARQL")
  void hasNoneByDefault() throws IOException {
    ConfigurationMapper.Result result = map("");

    assertThat(result.rest().tenants().getFirst().endpoints())
        .hasSize(2)
        .doesNotHaveAnyElementsOfTypes(EndpointConfiguration.Sparql.class);
    assertThat(result.dataSources())
        .allSatisfy(source -> assertThat(source.callerQueries()).isEmpty());
  }

  @Test
  @DisplayName("AC-6.4 what does not belong to this kind of endpoint is refused, each by name")
  void refusesOtherSettings() throws IOException {
    String where = "endpoint 'sparql' of tenant 'example': ";
    assertThat(
            map("""
                      endpoints:
                        sparql:
                          kind: sparql
                          path: "/query/{x}"
                          data-source: missing
                          location: /a
                          resource: "{base}/b"
                          default-profile: c
                          profiles: { c: { queries: [ d ] } }
                          large-properties: []
                """)
                .violations())
        .containsExactlyInAnyOrder(
            where + "the path '/query/{x}' has a variable",
            where + "the data source 'missing' is not configured",
            where + "a SPARQL endpoint has no location",
            where + "a SPARQL endpoint has no resource",
            where + "a SPARQL endpoint has no default-profile",
            where + "a SPARQL endpoint has no profiles",
            where + "a SPARQL endpoint has no large-properties");
  }

  @Test
  @DisplayName("AC-6.4 a pool for queries that nobody can wait for is refused")
  void refusesPool() throws IOException {
    assertThat(
            ConfigurationMapperTest.map(START.replace("max-wait: 5s", "max-wait: 0s")).violations())
        .containsExactly(
            "data source 'public-store': the max-wait of its query-pool must be longer than zero");
  }

  @Test
  @DisplayName("AC-6.5 switching the endpoint on leaves the version of the configuration alone")
  void keepsVersion() throws IOException {
    String endpoints =
        """
              endpoints:
                description: { kind: document, path: "/doc/{id}", resource: "{base}/id/{id}" }
        """;

    assertThat(version(map(endpoints + "  sparql: { kind: sparql, path: /sparql }\n")))
        .isEqualTo(version(map(endpoints)));
  }

  @Test
  @DisplayName("AC-5.6 the number of queries of a client is that of the tenant, or the default")
  void findsConcurrent() throws IOException {
    String endpoints = "      endpoints: { q: { kind: sparql, path: /q } }\n";

    assertThat(concurrent(map(endpoints))).isEqualTo(2);
    assertThat(concurrent(map(endpoints + "      rate-limits: { sparql: { concurrent: 5 } }\n")))
        .isEqualTo(5);
  }

  private static int concurrent(ConfigurationMapper.Result result) {
    return ((EndpointConfiguration.Sparql)
            result.rest().tenants().getFirst().endpoints().getFirst())
        .maxConcurrent();
  }

  @Test
  @DisplayName("ADR 0018 the secret of the log is in no text about the configuration")
  void hidesSecret() throws IOException {
    SpiegelProperties properties =
        new SpiegelProperties(1, 1, "hush", null, null, null, null, null);

    assertThat(properties.toString()).doesNotContain("hush");
    assertThat(ConfigurationMapperTest.map(START + "  query-log-secret: hush\n").toString())
        .doesNotContain("hush");
  }

  private static String version(ConfigurationMapper.Result result) {
    assertThat(result.violations()).isEmpty();
    return ConfigurationVersion.of(result.rest().tenants().getFirst(), null, result.dataSources());
  }

  private static SparqlEndpointConfiguration source(
      ConfigurationMapper.Result result, String name) {
    return result.dataSources().stream()
        .filter(source -> source.name().equals(name))
        .findFirst()
        .orElseThrow();
  }

  /** The configuration of a tenant, whose settings are indented by six spaces. */
  private static ConfigurationMapper.Result map(String tenant) throws IOException {
    return ConfigurationMapperTest.map(START + tenant.indent(6 - indentation(tenant)));
  }

  private static int indentation(String text) {
    return text.length() - text.stripLeading().length();
  }
}
