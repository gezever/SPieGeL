package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;

/** The version of a tenant's configuration (ADR 0020). */
class ConfigurationVersionTest {

  private static final String CONFIGURATION =
      """
      spiegel:
        data-sources:
          store: { kind: sparql, url: "http://store.example/sparql", timeout: 20s }
          other: { kind: sparql, url: "http://other.example/sparql" }
        tenants:
          example:
            base: https://data.example.org
            default-data-source: store
            max-triples: 500
            max-age: 60s
            data-version: { interval: 30s, query: "SELECT v1" }
            endpoints:
              id: { kind: redirect, path: "/id/{id}", location: "/doc/{id}" }
              doc:
                kind: document
                path: /doc/{id}
                resource: "{base}/id/{id}"
                default-profile: full
                profiles:
                  full: { queries: [ "Q1", "Q2" ] }
                  summary: { queries: [ "Q3" ] }
      """;

  @Test
  @DisplayName("AC-1.6 the version is the same on every node and after every start")
  void isStable() throws IOException {
    // The hash of the parts in their order. Another value here means other entity tags for all
    // clients.
    assertThat(version(CONFIGURATION)).isEqualTo("0f050a472aab7693");
  }

  @Test
  @DisplayName("AC-1.6 the order of endpoints and profiles in the file does not matter")
  void ignoresOrder() throws IOException {
    String id = "        id: { kind: redirect, path: \"/id/{id}\", location: \"/doc/{id}\" }\n";
    String full = "            full: { queries: [ \"Q1\", \"Q2\" ] }\n";
    assertThat(CONFIGURATION).contains(id, full);

    String reordered = CONFIGURATION.replace(id, "").replace(full, "") + full + id;

    assertThat(version(reordered)).isEqualTo(version(CONFIGURATION));
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      value = {
        "https://data.example.org, https://other.example.org",
        "store.example/sparql, store.example/query",
        "max-triples: 500, max-triples: 501",
        "SELECT v1, SELECT v2",
        "path: /doc/{id}, path: /doc/{id:[0-9]+}",
        "resource: \"{base}, resource: \"https://x.example",
        "default-profile: full, default-profile: summary",
        "Q3, Q4",
        "`[ \"Q1\", \"Q2\" ]`, `[ \"Q2\", \"Q1\" ]`",
        "`[ \"Q1\", \"Q2\" ]`, `[ \"Q1Q2\" ]`",
        "default-profile: full, `default-profile: full\n          data-source: other`",
        "default-profile: full, `default-profile: full\n          describes: document-and-fragments`"
      })
  @DisplayName("AC-1.6 everything that determines a description gives another version")
  void changesWithDescription(String original, String replacement) throws IOException {
    assertThat(CONFIGURATION).contains(original);

    assertThat(version(CONFIGURATION.replace(original, replacement)))
        .isNotEqualTo(version(CONFIGURATION));
  }

  @ParameterizedTest
  @CsvSource({
    "max-age: 60s, max-age: 10s",
    "interval: 30s, interval: 90s",
    "timeout: 20s, timeout: 5s",
    "'timeout: 20s', 'pool: { size: 2 }'",
    "'timeout: 20s', 'credential-key: reader'",
    "'default-profile: full', 'default-profile: full\n          describes: resource'",
    // Feature 009: descriptions stay as they are when people are sent elsewhere
    "'default-profile: full', 'html: \"https://x.example/{id}\"\n          default-profile: full'"
  })
  @DisplayName("ADR 0020 what does not change a description leaves the version as it is")
  void ignoresLimits(String original, String replacement) throws IOException {
    assertThat(CONFIGURATION).contains(original);
    String credentials = "  credentials: { reader: { username: a, password: b } }\n";

    assertThat(version(CONFIGURATION.replace(original, replacement) + credentials))
        .isEqualTo(version(CONFIGURATION));
  }

  @Test
  @DisplayName("AC-4.7 of feature 003: the context in use counts, and others do not")
  void changesWithContextInUse(@TempDir Path directory) throws IOException {
    String older = withContexts("version: v1.0");
    String highest = withContexts("version: v1.1");

    assertThat(version(older)).isNotEqualTo(version(CONFIGURATION)).isNotEqualTo(version(highest));
    // The same context, but as the only one
    Path folder = Files.createDirectory(directory.resolve("contexts"));
    Path file = folder.resolve("v1.0.jsonld");
    String text =
        new ClassPathResource("contexts/versions/v1.0.jsonld")
            .getContentAsString(StandardCharsets.UTF_8);
    String alone = older.replace("classpath:contexts/versions/", folder.toUri().toString());
    Files.writeString(file, text);
    assertThat(version(alone)).isEqualTo(version(older));

    // Not allowed once it is published, but a client must not keep the old document then
    Files.writeString(file, text.replace("sinds", "vanaf"));
    assertThat(version(alone)).isNotEqualTo(version(older));
  }

  @Test
  @DisplayName("AC-4.3 of feature 004: a copy of the shipped query is another version")
  void changesWithOwnerOfQuery() throws IOException {
    String shipped =
        CONFIGURATION
            .replaceFirst("(?s) *default-profile: full.*", "")
            .replace(
                "    max-age: 60s\n",
                """
                    max-age: 60s
                      prefixes: { ex: "https://example.org/ns/" }
                      large-properties: [ { property: "ex:lid" } ]
                """);
    String query = DescriptionQueries.SHIPPED.getFirst().indent(20);
    String copied =
        shipped
            + "          profiles:\n            default:\n              queries:\n"
            + "                - |\n"
            + query;
    assertThat(queries(copied).byProfile()).isEqualTo(queries(shipped).byProfile());
    assertThat(queries(copied).shipped()).isFalse();
    assertThat(queries(shipped).shipped()).isTrue();

    // The copy also returns the members that SPieGeL leaves out of its own query
    assertThat(version(copied)).isNotEqualTo(version(shipped));

    String none = "[ { property: \"ex:lid\" } ]";
    assertThat(version(copied.replace(none, "[]"))).isEqualTo(version(shipped.replace(none, "[]")));
  }

  private static DescriptionQueries queries(String yaml) throws IOException {
    return ConfigurationMapperTest.map(yaml).dataSources().stream()
        .flatMap(dataSource -> dataSource.queries().values().stream())
        .findFirst()
        .orElseThrow();
  }

  private static String withContexts(String setting) {
    return CONFIGURATION.replace(
        "    max-age: 60s\n",
        "    max-age: 60s\n      json-ld: { contexts: 'classpath:contexts/versions/', "
            + setting
            + " }\n");
  }

  private static String version(String yaml) throws IOException {
    ConfigurationMapper.Result result = ConfigurationMapperTest.map(yaml);
    assertThat(result.violations()).isEmpty();
    return ConfigurationVersion.of(
        result.rest().tenants().getFirst(),
        result.settings().get("example").dataVersion(),
        result.dataSources());
  }
}
