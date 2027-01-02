package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** Story 5 of feature 011: trouble with the identity provider stays there. */
@ExtendWith(OutputCaptureExtension.class)
class AccessStartTest {

  private static final String PATH = "/doc/organisatie/42";

  @TempDir Path directory;

  private final StubSparqlEndpoint store = new StubSparqlEndpoint();
  private final StubIdentityProvider provider = new StubIdentityProvider();

  @AfterEach
  void stop() {
    provider.close();
  }

  @Test
  @DisplayName("AC-5.1, AC-5.2 SPieGeL starts without the provider, and serves the public data")
  void startsWithoutProvider(CapturedOutput output) throws IOException {
    provider.setDown(true);
    try (var spiegel = start("reader: internal")) {
      Http http = http(spiegel);

      assertThat(output).contains("The keys of identity provider 'login' cannot be read");
      assertThat(http.get(PATH).statusCode()).isEqualTo(200);
      var refused = get(http, provider.token("jo"));
      assertProblem(refused, 503, "identity-provider-unavailable");
      assertThat(header(refused, "Retry-After")).isEqualTo("30");
      assertThat(header(refused, "Cache-Control")).isEqualTo("no-store");
      // Anybody can cause these, so they are no errors in the log. The warning above is there once
      assertThat(output.getAll().lines().filter(line -> line.contains(PATH + " 503 ")))
          .hasSize(1)
          // As text or as JSON: the first test in this process decides on the format for all
          .allMatch(line -> line.matches(".*\\bINFO\\b.*"));
      assertThat(output).doesNotContain("RetryLaterException");

      provider.setDown(false);
      assertThat(get(http, provider.token("jo")).statusCode()).isEqualTo(200);
      assertThat(output).contains("can be read again");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @Timeout(60)
  @DisplayName("AC-5.1 a provider that does not answer holds up the start for a few seconds only")
  void startsWithSlowProvider(boolean trickling) throws IOException {
    try (var spiegel = start("reader: internal")) {
      assertThat(spiegel.isRunning()).isTrue();
    }
    long usual = System.nanoTime();
    if (trickling) {
      provider.setTrickling(true);
    } else {
      provider.setDelay(Duration.ofSeconds(20));
    }
    try (var spiegel = start("reader: internal")) {
      assertThat(http(spiegel).get(PATH).statusCode()).isEqualTo(200);
    }
    assertThat(Duration.ofNanos(System.nanoTime() - usual)).isLessThan(Duration.ofSeconds(12));
  }

  @Test
  @DisplayName("AC-5.3, AC-5.4 the keys are read at the start, and a new one when it is used")
  void readsKeysAtStart() throws IOException {
    try (var spiegel = start("reader: internal")) {
      Http http = http(spiegel);
      assertThat(provider.readings()).isEqualTo(1);

      JWK added = StubIdentityProvider.key("second");
      provider.publish(added);
      String other = provider.token(added, JWSAlgorithm.ES256, "JWT", claims -> {});
      assertThat(get(http, other).statusCode()).isEqualTo(200);

      provider.setDown(true);
      assertThat(get(http, provider.token("jo")).statusCode()).isEqualTo(200);
      assertThat(get(http, other).statusCode()).isEqualTo(200);
      assertThat(provider.readings()).isEqualTo(2);
    }
  }

  @Test
  @DisplayName("AC-4.4 SPieGeL does not start with the name of a role that Spring would change")
  void refusesNamesThatSpringChanges(CapturedOutput output) {
    assertThatThrownBy(() -> start("\"my:reader\": internal, plain_Role.x-1: internal"))
        .isInstanceOf(Exception.class);

    assertThat(output)
        .contains("APPLICATION FAILED TO START")
        .contains("the role 'my:reader' has to be written as \"[my:reader]\"")
        .doesNotContain("plain_Role");
  }

  @Test
  @DisplayName("AC-4.4 between brackets, a role can have any name")
  void startsWithNameBetweenBrackets() throws IOException {
    try (var spiegel = start("\"[my_reader:x]\": internal")) {
      assertThat(spiegel.isRunning()).isTrue();
    }
  }

  private static Http http(ConfigurableApplicationContext spiegel) {
    return new Http(spiegel.getEnvironment().getProperty("local.server.port", Integer.class));
  }

  private static HttpResponse<String> get(Http http, String token) {
    return http.get(PATH, "Authorization", "Bearer " + token);
  }

  private ConfigurableApplicationContext start(String role) throws IOException {
    String yaml =
        """
        spiegel:
          identity-providers:
            login: { issuer: "%s", audience: example }
          data-sources:
            store: { kind: sparql, url: "%s" }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              access:
                identity-provider: login
                roles: { %s }
        """
            .formatted(provider.issuer(), store.url(), role);
    Path file = Files.writeString(directory.resolve("spiegel.yml"), yaml);
    return new SpringApplicationBuilder(SpiegelApplication.class)
        .run(
            "--server.port=0",
            "--logging.structured.format.console=",
            "--spring.config.additional-location=" + file.toUri());
  }
}
