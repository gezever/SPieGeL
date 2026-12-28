package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Stories 4 and 6 of feature 003, as far as they show when SPieGeL starts: the whole application is
 * started with context files in a folder.
 */
@ExtendWith(OutputCaptureExtension.class)
class ContextConfigurationTest {

  private static final String CONTEXT =
      """
      {
        "@context": {
          "@version": 1.1,
          "id": "@id",
          "type": { "@id": "@type", "@container": "@set" },
          "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
          "label": { "@id": "rdfs:label", "@container": ["@language", "@set"] }
        }
      }
      """;

  @TempDir Path directory;
  private Path contexts;

  @BeforeEach
  void createFolder() throws IOException {
    contexts = Files.createDirectory(directory.resolve("contexts"));
  }

  @Test
  @DisplayName("AC-4.6 every version is read, and the configured one is in use")
  void readsContexts() throws IOException {
    write("v1.0.jsonld", CONTEXT);
    write("v1.1.jsonld", CONTEXT.replace("\"rdfs\":", "\"naam\": \"urn:example:é\", \"rdfs\":"));

    assertThat(start("contexts: '%s'".formatted(contexts.toUri())).inUse()).hasToString("v1.1");
    JsonLdContexts older = start("{ contexts: '%s', version: v1.0 }".formatted(contexts.toUri()));
    assertThat(older.inUse()).hasToString("v1.0");
    assertThat(older.files().values())
        .containsExactlyInAnyOrder(
            CONTEXT, Files.readString(contexts.resolve("v1.1.jsonld"), StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("A folder needs no slash at the end, and can be a mounted Kubernetes ConfigMap")
  void readsMountedFolder() throws IOException {
    // How Kubernetes mounts one: links to a hidden folder that is replaced as a whole
    Path version = Files.createDirectory(contexts.resolve("..2026_12_28"));
    Files.writeString(version.resolve("v1.0.jsonld"), CONTEXT);
    Files.createSymbolicLink(contexts.resolve("..data"), Path.of("..2026_12_28"));
    Files.createSymbolicLink(contexts.resolve("v1.0.jsonld"), Path.of("..data/v1.0.jsonld"));

    assertThat(start("contexts: 'file:%s'".formatted(contexts)).files()).hasSize(1);
  }

  @Test
  @DisplayName("A folder on the class path works too")
  void readsClassPath() throws IOException {
    assertThat(start("contexts: classpath:contexts/example/").inUse()).hasToString("v1.0");
  }

  @Test
  @DisplayName("AC-6.3 a domain without contexts starts, as before")
  void startsWithoutContexts() throws IOException {
    assertThat(start(null)).isNull();
  }

  @Test
  @DisplayName("AC-4.3, AC-4.4, AC-4.5 everything that is wrong is named at once")
  void namesEveryViolation(CapturedOutput output) throws IOException {
    write("v1.0.jsonld", CONTEXT);
    write("v1.1.jsonld", CONTEXT.replace("rdfs:label", "rdfs:comment"));
    write("v1.3.jsonld", "{ \"@context\": \"https://example.org/context.jsonld\" }");
    write("v1.4.json", CONTEXT);

    assertRefused(
        "{ contexts: '%s', version: v1.2 }".formatted(contexts.toUri()),
        output,
        "tenant 'example': the contexts in '" + contexts.toUri() + "': v1.1.jsonld: 'label' is not",
        "version v1.2 is missing",
        "v1.3.jsonld: it refers to another context",
        "v1.4.json: the name is not that of a version",
        "the version 'v1.2' to use does not exist");
  }

  @Test
  @DisplayName("AC-4.4 a file that is not in UTF-8 is refused")
  void refusesOtherEncoding(CapturedOutput output) throws IOException {
    Files.write(
        contexts.resolve("v1.0.jsonld"),
        CONTEXT.replace("label\":", "läbel\":").getBytes(StandardCharsets.ISO_8859_1));

    assertRefused(
        "contexts: '%s'".formatted(contexts.toUri()), output, "v1.0.jsonld: not in UTF-8");
  }

  @Test
  @DisplayName("AC-4.5 a link to a file that does not exist is refused, and not skipped")
  void refusesDanglingLink(CapturedOutput output) throws IOException {
    write("v1.0.jsonld", CONTEXT);
    Files.createSymbolicLink(contexts.resolve("v1.1.jsonld"), Path.of("none.jsonld"));

    assertRefused(
        "contexts: '%s'".formatted(contexts.toUri()), output, "v1.1.jsonld: cannot be read");
  }

  @Test
  @DisplayName("AC-4.5 a file that SPieGeL may not read is refused, and not skipped")
  void refusesFileWithoutPermission(CapturedOutput output) throws IOException {
    write("v1.0.jsonld", CONTEXT);
    write("v1.1.jsonld", CONTEXT);
    Path file = contexts.resolve("v1.1.jsonld");
    Files.setPosixFilePermissions(file, Set.of());
    assumeFalse(Files.isReadable(file), "root may read every file");

    assertRefused(
        "contexts: '%s'".formatted(contexts.toUri()), output, "v1.1.jsonld: cannot be read");
  }

  @Test
  @DisplayName("A folder among the contexts is skipped")
  void skipsFolder() throws IOException {
    write("v1.0.jsonld", CONTEXT);
    Files.writeString(Files.createDirectory(contexts.resolve("old")).resolve("x.txt"), "x");

    assertThat(start("contexts: '%s'".formatted(contexts.toUri())).files()).hasSize(1);
  }

  @Test
  @DisplayName("AC-4.5 an empty folder, or one that does not exist, is refused")
  void refusesEmptyFolder(CapturedOutput output) {
    assertRefused("contexts: '%s'".formatted(contexts.toUri()), output, "there is no context");
    assertRefused(
        "contexts: '%selsewhere/'".formatted(directory.toUri()),
        output,
        "elsewhere/': there is no context");
    assertRefused("contexts: 'classpath:none/'", output, "'classpath:none/': there is no context");
  }

  @ParameterizedTest
  @ValueSource(strings = {"contexts/example/", "https://example.org/contexts/", "classpath*:x/"})
  @DisplayName("AC-4.4 a location without file: or classpath: is refused, and nothing is fetched")
  void refusesOtherLocation(String location, CapturedOutput output) {
    assertRefused(
        "contexts: '%s'".formatted(location),
        output,
        "the location '" + location + "' of the contexts does not start with file: or classpath:");
  }

  @Test
  @DisplayName("A version without a location is refused")
  void refusesVersionAlone(CapturedOutput output) {
    assertRefused("version: v1.0", output, "jsonLd.contexts", "is required");
  }

  @ParameterizedTest
  @CsvSource({
    "/context/{id}, belongs to SPieGeL",
    "/context/a/{id}, belongs to SPieGeL",
    "'/context/{*id}', belongs to SPieGeL",
    "/assets/{id}, belongs to SPieGeL",
    "/{id}/assets, can match the same path as /assets/{file}",
    "/{id}/context, can match the same path as /context/{file}",
    "/{id}/v1.0, would get requests for JSON-LD contexts",
    "/{id}/v2.13.jsonld, would get requests for JSON-LD contexts",
    "/{id:[a-z]+}/v1.0, would get requests for JSON-LD contexts"
  })
  @DisplayName("FR-4 an endpoint cannot take the path of the contexts, also without any context")
  void refusesReservedPath(String path, String reason, CapturedOutput output) {
    assertThatThrownBy(() -> run(null, path)).isInstanceOf(Exception.class);
    assertThat(output)
        .contains("APPLICATION FAILED TO START")
        .contains("endpoint 'one' of tenant 'example'", reason);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/{concept}/{id}",
        "/{*id}",
        "/{id}/list",
        "/{id}/v1",
        "/{id:[0-9]+}/v1.0",
        "/{id}/v1.0/list",
        "/context",
        "/contexts/{id}",
        "/{id}"
      })
  @DisplayName("FR-4 a wider or another path is allowed")
  void allowsOtherPath(String path) throws IOException {
    String variable = path.contains("id") ? "{id}" : "1";
    assertThat(run(null, path, variable)).isNull();
  }

  private void write(String name, String content) throws IOException {
    Files.writeString(contexts.resolve(name), content);
  }

  private void assertRefused(String jsonLd, CapturedOutput output, String... names) {
    assertThatThrownBy(() -> start(jsonLd)).isInstanceOf(Exception.class);
    assertThat(output).contains("APPLICATION FAILED TO START").contains(names);
  }

  private JsonLdContexts start(String jsonLd) throws IOException {
    return run(jsonLd, "/doc/{id}");
  }

  private JsonLdContexts run(String jsonLd, String path) throws IOException {
    return run(jsonLd, path, "{id}");
  }

  /** Starts SPieGeL, stops it again, and returns the contexts that it had. */
  private JsonLdContexts run(String jsonLd, String path, String id) throws IOException {
    String yaml =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "http://localhost:1/sparql" }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              %s
              endpoints:
                one: { kind: document, path: "%s", resource: "{base}/id/%s" }
        """
            .formatted(
                jsonLd == null
                    ? ""
                    : "json-ld: " + (jsonLd.startsWith("{") ? jsonLd : "{ " + jsonLd + " }"),
                path,
                id);
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    try (var spiegel =
        new SpringApplicationBuilder(SpiegelApplication.class)
            .run("--server.port=0", "--spring.config.additional-location=" + file.toUri())) {
      return spiegel
          .getBean(ConfigurationMapper.Result.class)
          .rest()
          .tenants()
          .getFirst()
          .contexts();
    }
  }
}
