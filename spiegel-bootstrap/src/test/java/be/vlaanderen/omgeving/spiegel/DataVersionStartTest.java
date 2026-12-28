package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** What happens with the data version when SPieGeL starts (feature 002, FR-2). */
@ExtendWith(OutputCaptureExtension.class)
class DataVersionStartTest {

  @TempDir Path directory;

  private final StubSparqlEndpoint store = new StubSparqlEndpoint();

  @Test
  @DisplayName("AC-6.5 the log holds the configuration version, and each data version")
  void logsVersions(CapturedOutput output) throws IOException {
    store.setVersion("2026-12-27\\n" + "x".repeat(200)); // an escape in the JSON of the answer

    try (var spiegel = start("/versioned", "1s")) {
      assertThat(output)
          .containsPattern("Tenant 'example' has configuration version [0-9a-f]{16}\"")
          .containsPattern("\"configuration_version\":\"[0-9a-f]{16}\"")
          .contains("Tenant 'example' has data version '2026-12-27?xxx")
          .contains("\"data_version\":\"2026-12-27?xxx")
          .doesNotContain("x".repeat(100));

      store.setVersion("next");

      await().until(() -> output.toString().contains("Tenant 'example' has data version 'next'"));
      assertThat(output.toString().split("has configuration version")).hasSize(2);
    }
  }

  @Test
  @DisplayName("AC-1.6 the version is known when the first request arrives")
  void knowsVersionAtFirstRequest() throws IOException {
    try (var spiegel = start("/versioned", "1h")) {
      assertThat(store.versionCount()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("AC-1.3, AC-1.6 after a restart a tag still gives 304, without a description query")
  void keepsTagsAfterRestart() throws IOException {
    String tag;
    try (var spiegel = start("/versioned", "1h")) {
      tag = Http.header(http(spiegel).get("/doc/x/1"), "ETag");
    }
    store.queries().clear();

    try (var spiegel = start("/versioned", "1h")) {
      var notModified = http(spiegel).get("/doc/x/1", "If-None-Match", tag);
      assertThat(notModified.statusCode()).isEqualTo(304);
      // Whether the description is complete is not known, and a cache would take Link over
      assertThat(notModified.headers().allValues("Link")).isEmpty();
      assertThat(store.requestCount()).isZero();
      assertThat(Http.header(http(spiegel).get("/doc/x/1"), "ETag")).isEqualTo(tag);
    }

    try (var spiegel = start("/versioned", "1h", "--spiegel.defaults.max-triples=5")) {
      var response = http(spiegel).get("/doc/x/1", "If-None-Match", tag);
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(Http.header(response, "ETag")).isNotEqualTo(tag);
    }
  }

  @Test
  @DisplayName("AC-4.7 of feature 003: after another context comes into use, an old tag gives 200")
  void changesTagsWithContext() throws IOException {
    String contexts = "--spiegel.tenants.example.json-ld.contexts=classpath:contexts/versions/";
    String older = "--spiegel.tenants.example.json-ld.version=v1.0";
    String tag;
    try (var spiegel = start("/versioned", "1h", contexts, older)) {
      tag = Http.header(http(spiegel).get("/doc/x/1.jsonld"), "ETag");
    }

    try (var spiegel = start("/versioned", "1h", contexts, older)) {
      assertThat(http(spiegel).get("/doc/x/1.jsonld", "If-None-Match", tag).statusCode())
          .isEqualTo(304);
    }
    try (var spiegel = start("/versioned", "1h", contexts)) {
      var response = http(spiegel).get("/doc/x/1.jsonld", "If-None-Match", tag);
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.body()).contains("/context/v1.1.jsonld");
      assertThat(Http.header(response, "ETag")).isNotEqualTo(tag);
    }
  }

  private static Http http(ConfigurableApplicationContext spiegel) {
    return new Http(spiegel.getEnvironment().getProperty("local.server.port", int.class));
  }

  @Test
  @DisplayName("AC-2.10 while the version was never read, the fixed lifetime applies")
  void fallsBackOnLifetime(CapturedOutput output) throws IOException {
    store.setVersionAnswer(500, "text/plain", StubSparqlEndpoint.SECRET);

    try (var spiegel = start("/versioned", "1s")) {
      Http http = http(spiegel);
      assertThat(output).contains("cannot be read, so a fixed lifetime is in use");
      http.get("/doc/x/1");
      http.get("/doc/x/1");
      assertThat(store.requestCount()).isEqualTo(1);
      pause();
      http.get("/doc/x/1");
      assertThat(store.requestCount()).isEqualTo(2);

      store.setVersion("known");
      await().until(() -> output.toString().contains("has data version 'known'"));
      assertThat(http.get("/doc/x/1").body()).contains("\"known\"");
      assertThat(store.requestCount()).isEqualTo(3);
      pause();
      http.get("/doc/x/1");
      assertThat(store.requestCount()).isEqualTo(3);
    }
  }

  @Test
  @DisplayName("AC-2.10 a data source that never answers holds the start up for its time-out only")
  void startsWithoutAnswer(CapturedOutput output) throws IOException {
    try (var spiegel = start("/silent", "1h")) {
      assertThat(output)
          .contains("did not answer within 300 ms for the data version of tenant 'example'");
      assertThat(spiegel.isRunning()).isTrue();
    }
  }

  private static void pause() {
    await().pollDelay(Duration.ofMillis(1_300)).until(() -> true);
  }

  private ConfigurableApplicationContext start(String path, String interval, String... settings)
      throws IOException {
    String yaml =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "%s", timeout: 300ms }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              cache-lifetime: 1s
              data-version: { interval: %s, query: "SELECT ?v WHERE { the version }" }
        """
            .formatted(store.base() + path, interval);
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            Stream.concat(
                    Stream.of(
                        "--server.port=0", "--spring.config.additional-location=" + file.toUri()),
                    Stream.of(settings))
                .toArray(String[]::new));
  }
}
