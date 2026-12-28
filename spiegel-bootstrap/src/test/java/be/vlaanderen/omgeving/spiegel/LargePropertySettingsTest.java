package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Document;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** Story 5 of feature 004, as far as it shows when SPieGeL starts. */
@ExtendWith(OutputCaptureExtension.class)
class LargePropertySettingsTest {

  private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
  private static final String ORG = "http://www.w3.org/ns/org#";

  private static final String STORE =
      """
      spiegel:
        data-sources:
          store: { kind: sparql, url: "http://127.0.0.1:1/sparql" }
      """;

  private static final String CONTEXT =
      """
      { "@context": {
          "@version": 1.1,
          "id": "@id",
          "type": { "@id": "@type", "@container": "@set" },
          "hydra": "http://www.w3.org/ns/hydra/core#",
          "skos": "http://www.w3.org/2004/02/skos/core#",
          "Collection": "hydra:Collection",
          "PartialCollectionView": "hydra:PartialCollectionView",
          "collection": { "@id": "hydra:collection", "@type": "@id", "@container": "@set" },
          "memberAssertion": { "@id": "hydra:memberAssertion", "@type": "@id" },
          "subject": { "@id": "hydra:subject", "@type": "@id" },
          "property": { "@id": "hydra:property", "@type": "@id" },
          "lid": { "@id": "hydra:member", "@type": "@id", "@container": "@set" },
          "view": { "@id": "hydra:view", "@type": "@id" },
          "first": { "@id": "hydra:first", "@type": "@id" },
          "previous": { "@id": "hydra:previous", "@type": "@id" },
          "next": { "@id": "hydra:next", "@type": "@id" }
      } }
      """;

  @TempDir Path directory;

  @Test
  @DisplayName("AC-5.2 a configuration of feature 003 has no large properties")
  void noneByDefault() throws IOException {
    try (var spiegel = start(tenant(""))) {
      assertThat(largeProperties(spiegel, "description")).isEmpty();
      assertThat(names(spiegel, "description")).isEmpty();
    }
  }

  @Test
  @DisplayName("AC-5.3 the most specific level that names any replaces the others as a whole")
  void mostSpecificLevelWins() throws IOException {
    String shared =
        """
          defaults:
            page-size: 20
            prefixes: { skos: "http://www.w3.org/2004/02/skos/core#", org: "http://wrong.example/" }
            large-properties: [ { property: "skos:member" }, { property: "skos:narrower", page-size: 5 } ]
        """;
    String endpoints =
        """
              endpoints:
                inherits: { kind: document, path: "/a/{id}", resource: "{base}/id/{id}" }
                own:
                  kind: document
                  path: /b/{id}
                  resource: "{base}/id/{id}"
                  large-properties: [ { property: "org:hasMember" } ]
                none:
                  kind: document
                  path: /c/{id}
                  resource: "{base}/id/{id}"
                  large-properties: []
        """;
    LargeProperty member = new LargeProperty("skos", SKOS, "member", 20);
    LargeProperty narrower = new LargeProperty("skos", SKOS, "narrower", 5);

    try (var spiegel =
        start(shared + tenant("      prefixes: { org: \"" + ORG + "\" }\n" + endpoints))) {
      assertThat(largeProperties(spiegel, "inherits")).containsExactly(member, narrower);
      assertThat(largeProperties(spiegel, "own"))
          .containsExactly(new LargeProperty("org", ORG, "hasMember", 20));
      assertThat(largeProperties(spiegel, "none")).isEmpty();
      assertThat(names(spiegel, "inherits")).containsExactly("skos:member", "skos:narrower");
      assertThat(names(spiegel, "own")).containsExactly("org:hasMember");
    }
    String own =
        "      page-size: 30\n      large-properties: [ { property: \"skos:narrower\" } ]\n";
    try (var spiegel = start(shared + tenant(own + endpoints))) {
      assertThat(largeProperties(spiegel, "inherits"))
          .containsExactly(new LargeProperty("skos", SKOS, "narrower", 30));
    }
  }

  @Test
  @DisplayName("AC-5.4 every faulty prefix, property and page size is named at once")
  void namesEveryViolation(CapturedOutput output) {
    assertRefused(
        """
              page-size: 1001
              max-triples: 200
              prefixes: { skos: "http://www.w3.org/2004/02/skos/core#", same: "http://www.w3.org/2004/02/skos/core#", bad: "not an iri" }
              large-properties:
                - { property: "org:hasMember", page-size: 10 }
                - { property: "skos:member", page-size: 10 }
                - { property: "same:member", page-size: 10 }
                - { property: "skos:a/b", page-size: 10 }
                - { property: "member", page-size: 10 }
                - { property: "skos:none", page-size: 0 }
                - { property: "skos:many", page-size: 200 }
        """,
        output,
        "tenant 'example': the page-size must be from 1 to 1000, not 1001",
        "tenant 'example': the prefix 'bad' stands for 'not an iri', which is not an IRI",
        "tenant 'example': the prefix of the large property 'org:hasMember' is not configured",
        "tenant 'example': 'skos:member' and 'same:member' are the same large property",
        "tenant 'example': the large property 'skos:a/b' is not a prefixed name",
        "tenant 'example': the large property 'member' is not a prefixed name",
        "the page-size of the large property 'skos:none' must be from 1 to 1000, not 0",
        "the page-size of the large property 'skos:many' must be less than max-triples, which is"
            + " 200");
  }

  @Test
  @DisplayName("AC-5.5 a prefix means the same as in the JSON-LD context")
  void refusesOtherMeaning(CapturedOutput output) throws IOException {
    assertRefused(
        contexts(CONTEXT) + "      prefixes: { skos: \"https://other.example/\" }\n",
        output,
        "tenant 'example': the prefix 'skos' stands for 'https://other.example/', but for '"
            + SKOS
            + "' in the JSON-LD context");
  }

  @Test
  @DisplayName("AC-5.6 the log names the terms for lists that the context lacks, once")
  void namesMissingTerms(CapturedOutput output) throws IOException {
    String large =
        "      prefixes: { skos: \""
            + SKOS
            + "\" }\n      large-properties: [ { property: \"skos:member\" } ]\n";

    start(tenant(contexts(CONTEXT) + large)).close();
    assertThat(output).doesNotContain("has no names for");

    start(tenant(contexts(CONTEXT.replace("hydra:next", "hydra:last")))).close();
    assertThat(output).doesNotContain("has no names for");

    start(tenant(contexts(CONTEXT.replace("hydra:next", "hydra:last")) + large)).close();
    assertThat(output.toString().split("has no names for")).hasSize(2);
    assertThat(output)
        .contains(
            "The JSON-LD context of tenant 'example' has no names for these terms of lists:"
                + " hydra:next");
  }

  @ParameterizedTest
  @CsvSource({
    "skos:member, skos:narrower",
    "page-size: 10, page-size: 11",
    "core#, other#",
  })
  @DisplayName("AC-4.3 large properties and page sizes are part of the configuration version")
  void changesVersion(String original, String replacement) throws IOException {
    String configuration =
        tenant(
            """
                  prefixes: { skos: "http://www.w3.org/2004/02/skos/core#" }
                  large-properties: [ { property: "skos:member", page-size: 10 } ]
            """);
    assertThat(configuration).contains(original);

    assertThat(version(configuration.replace(original, replacement)))
        .isNotEqualTo(version(configuration))
        .isNotEqualTo(version(tenant("")));
  }

  private String version(String yaml) throws IOException {
    try (var spiegel = start(yaml)) {
      var configuration = spiegel.getBean(ConfigurationMapper.Result.class);
      return ConfigurationVersion.of(
          configuration.rest().tenants().getFirst(), null, configuration.dataSources());
    }
  }

  private String contexts(String context) throws IOException {
    Path folder = Files.createDirectories(directory.resolve("contexts"));
    Files.writeString(folder.resolve("v1.0.jsonld"), context);
    return "      json-ld: { contexts: '" + folder.toUri() + "' }\n";
  }

  private static String tenant(String settings) {
    return "  tenants:\n    example:\n      base: https://data.example.org\n"
        + "      default-data-source: store\n"
        + settings;
  }

  private static List<LargeProperty> largeProperties(
      ConfigurableApplicationContext spiegel, String endpoint) {
    return spiegel
        .getBean(ConfigurationMapper.Result.class)
        .dataSources()
        .getFirst()
        .queries()
        .get("example." + endpoint)
        .largeProperties();
  }

  private static List<String> names(ConfigurableApplicationContext spiegel, String endpoint) {
    return spiegel
        .getBean(ConfigurationMapper.Result.class)
        .rest()
        .tenants()
        .getFirst()
        .endpoints()
        .stream()
        .filter(configured -> configured.key().equals("example." + endpoint))
        .flatMap(configured -> ((Document) configured).largeProperties().stream())
        .map(property -> property.name())
        .toList();
  }

  private void assertRefused(String settings, CapturedOutput output, String... violations) {
    assertThatThrownBy(() -> start(tenant(settings))).isInstanceOf(Exception.class);
    assertThat(output).contains("APPLICATION FAILED TO START").contains(violations);
  }

  private ConfigurableApplicationContext start(String yaml) throws IOException {
    Path file = Files.writeString(directory.resolve("spiegel.yml"), STORE + yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            "--server.port=0",
            "--logging.structured.format.console=",
            "--spring.config.additional-location=" + file.toUri());
  }
}
