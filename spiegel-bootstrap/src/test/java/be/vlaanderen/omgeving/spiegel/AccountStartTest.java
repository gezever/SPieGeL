package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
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

/** The check at the start that a data source looks at accounts (feature 011, AC-3.6). */
@ExtendWith(OutputCaptureExtension.class)
class AccountStartTest {

  private static final String IGNORES = "answers to an account that does not exist";
  private static final String UNKNOWN = "It could not be checked whether data source 'store'";
  private static final String TWO_LEVELS = "levels: { internal: { credential-key: i } }";

  @TempDir Path directory;

  private final StubSparqlEndpoint store = new StubSparqlEndpoint();
  private final List<String> accounts = new CopyOnWriteArrayList<>();

  @BeforeEach
  void refuseAccounts() {
    answerWith(401);
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403})
  @DisplayName("AC-3.6 with a store that refuses an unknown account, SPieGeL starts")
  void startsWithAccounts(int status, CapturedOutput output) throws IOException {
    answerWith(status);

    try (var spiegel = start("/scripted", "credential-key: p", TWO_LEVELS)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output).doesNotContain(IGNORES).doesNotContain(UNKNOWN);
      // Once for the address, and with none of the accounts that are configured
      assertThat(accounts).singleElement().asString().startsWith("spiegel-check-");
    }
  }

  @Test
  @DisplayName("AC-3.6 with two levels at a store that ignores accounts, SPieGeL does not start")
  void refusesStoreThatIgnoresAccounts(CapturedOutput output) {
    assertThatThrownBy(() -> start("/sparql", "credential-key: p", TWO_LEVELS))
        .isInstanceOf(Exception.class);

    assertThat(output)
        .contains("APPLICATION FAILED TO START")
        .contains("These data sources answer to an account that does not exist")
        .contains("'store'")
        .contains("/sparql-auth");
    assertThat(store.queries()).containsExactly("ASK {}");
  }

  @Test
  @DisplayName("AC-3.6 a public level without an account counts as well")
  void refusesStoreWithOneAccount() {
    assertThatThrownBy(() -> start("/sparql", TWO_LEVELS)).isInstanceOf(Exception.class);
  }

  @Test
  @DisplayName("AC-4.3 levels with an address of their own do not depend on accounts")
  void startsWithAddresses(CapturedOutput output) throws IOException {
    String levels = "levels: { internal: { url: \"%s/sparql?i\" } }".formatted(store.base());

    try (var spiegel = start("/sparql", levels)) {
      assertThat(spiegel.isRunning()).isTrue();
      // There is no account at all, so nothing is asked either
      assertThat(store.queries()).isEmpty();
    }
    try (var spiegel = start("/sparql", "credential-key: p", levels)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output).contains("Data source 'store' " + IGNORES);
      // The other address gets no account, so nothing is asked there
      assertThat(store.queries()).containsExactly("ASK {}");
    }
    String withAccount = levels.replace("?i\"", "?i\", credential-key: i");
    try (var spiegel = start("/sparql", "credential-key: p", withAccount)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(store.queries()).containsExactly("ASK {}", "ASK {}", "ASK {}");
    }
  }

  @Test
  @DisplayName("Question 7: with one account, as before this feature, there is a warning only")
  void warnsForOneLevel(CapturedOutput output) throws IOException {
    try (var spiegel = start("/sparql", "credential-key: p")) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output).contains("Data source 'store' " + IGNORES);
    }
  }

  @Test
  @DisplayName("A data source without accounts is not asked")
  void asksNothingWithoutAccount() throws IOException {
    try (var spiegel = start("/sparql")) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(store.queries()).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/failing", "/silent", "/moved", "/nothing-here"})
  @DisplayName("A store that cannot be checked gives a warning, and SPieGeL starts")
  void startsWithoutAnswer(String path, CapturedOutput output) throws IOException {
    try (var spiegel = start(path, "credential-key: p", TWO_LEVELS)) {
      assertThat(spiegel.isRunning()).isTrue();
      assertThat(output)
          .contains(UNKNOWN)
          .contains("all access levels with the same address get the same data")
          .doesNotContain(StubSparqlEndpoint.SECRET)
          .doesNotContain("spiegel-check-");
    }
  }

  private void answerWith(int status) {
    store.setScript(
        exchange -> {
          String account = exchange.getRequestHeaders().getFirst("Authorization");
          accounts.add(
              new String(
                  Base64.getDecoder().decode(account.substring("Basic ".length())),
                  StandardCharsets.UTF_8));
          StubSparqlEndpoint.answer(exchange, status, "text/plain", new byte[0]);
        });
  }

  private ConfigurableApplicationContext start(String path, String... settings) throws IOException {
    String yaml =
        """
        spiegel:
          credentials:
            p: { username: public, password: pw-public }
            i: { username: internal, password: pw-internal }
          data-sources:
            store:
              kind: sparql
              url: "%s"
              timeout: 1s
              %s
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
        """
            .formatted(store.base() + path, String.join("\n      ", settings));
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            "--server.port=0",
            "--logging.structured.format.console=",
            "--spring.config.additional-location=" + file.toUri());
  }
}
