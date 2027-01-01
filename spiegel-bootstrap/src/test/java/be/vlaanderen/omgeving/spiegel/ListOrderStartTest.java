package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** The check at the start that a data source can divide a list over pages (feature 004, AC-1.1). */
@ExtendWith(OutputCaptureExtension.class)
class ListOrderStartTest {

  private static final String WARNING = "It could not be checked whether data source 'store'";
  private static final String LARGE = "[ { property: \"ex:lid\" } ]";

  @TempDir Path directory;

  private final StubSparqlEndpoint store = new StubSparqlEndpoint();

  @Test
  @DisplayName("AC-1.1 with a data source that keeps the order, SPieGeL starts")
  void startsWithOrder(CapturedOutput output) throws IOException {
    try (var spiegel = start("/sparql", LARGE)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output).doesNotContain(WARNING);
      assertThat(store.queries()).hasSize(4).allMatch(query -> query.contains("VALUES"));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/unsorted", "/ignoring-case"})
  @DisplayName("AC-1.1 with a data source that would lose members, SPieGeL does not start")
  void refusesOtherOrder(String path, CapturedOutput output) {
    assertThatThrownBy(() -> start(path, LARGE)).isInstanceOf(Exception.class);

    assertThat(output)
        .contains("APPLICATION FAILED TO START")
        .contains("These data sources do not keep the order of lists")
        .contains("'store'")
        .contains("Let the data source sort text by character code");
  }

  @Test
  @DisplayName("Feature 011: every address that a level has is checked, and each address once")
  void checksAddressesOfLevels(CapturedOutput output) throws IOException {
    String levels = "/sparql\", levels: { internal: { url: \"%s\" }, secret: { url: \"%s\" } } }#";
    String same = store.base() + "/sparql?other";

    try (var spiegel = start(levels.formatted(same, same.replace("other", "third")), LARGE)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(store.queries()).hasSize(12);
    }
    String unsorted = store.base() + "/unsorted";
    assertThatThrownBy(() -> start(levels.formatted(same, unsorted), LARGE))
        .isInstanceOf(Exception.class);
    assertThat(output).contains("These data sources do not keep the order of lists");
  }

  @Test
  @DisplayName("Without large properties, the order does not matter and nothing is asked")
  void asksNothingWithoutLargeProperties() throws IOException {
    try (var spiegel = start("/unsorted", "[]")) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(store.requestCount()).isZero();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/failing", "/silent", "/garbage", "/html", "/protected", "/versioned"})
  @DisplayName("ADR 0033 a data source that cannot be checked gives a warning, and SPieGeL starts")
  void startsWithoutAnswer(String path, CapturedOutput output) throws IOException {
    try (var spiegel = start(path, LARGE)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output).contains(WARNING).doesNotContain(StubSparqlEndpoint.SECRET);
    }
  }

  private ConfigurableApplicationContext start(String path, String largeProperties)
      throws IOException {
    String yaml =
        """
        spiegel:
          data-sources:
            store: { kind: sparql, url: "%s", timeout: 1s }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              prefixes: { ex: "https://example.org/ns/" }
              large-properties: %s
        """
            .formatted(store.base() + path, largeProperties);
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            "--server.port=0",
            "--logging.structured.format.console=",
            "--spring.config.additional-location=" + file.toUri());
  }
}
