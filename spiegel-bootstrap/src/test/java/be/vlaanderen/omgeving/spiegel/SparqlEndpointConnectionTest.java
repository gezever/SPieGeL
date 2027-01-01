package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SparqlEndpointConnectionTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "HTTP/1.1 200 OK\r\nContent-Type: text/turtle\r\nContent-Length: 99\r\n\r\n<a"
      })
  @DisplayName("AC-4.3 a connection on which the answer is too late is closed")
  void closesConnectionAfterTimeout(String answer) throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Thread request =
          Thread.startVirtualThread(
              () ->
                  assertThatThrownBy(() -> describe(server, Duration.ofMillis(300)))
                      .isInstanceOf(SourceTimeoutException.class));
      try (Socket connection = server.accept()) {
        connection.setSoTimeout(3_000);
        connection.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
        // Reads until SPieGeL closes the connection, and fails if it does not
        assertThat(connection.getInputStream().readAllBytes()).isNotEmpty();
      }
      request.join();
    }
  }

  @Test
  @DisplayName("Reliability: a query is sent again, once, if the connection closes without answer")
  void repeatsQueryOnClosedConnection() throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      var description =
          CompletableFuture.supplyAsync(() -> describe(server, Duration.ofSeconds(5)));
      closeWithoutAnswer(server);
      try (Socket connection = server.accept()) {
        String body = "<https://data.example.org/id/a> <https://example.org/ns/b> 'c' .";
        connection
            .getOutputStream()
            .write(
                ("HTTP/1.1 200 OK\r\nContent-Type: text/turtle\r\nContent-Length: "
                        + body.length()
                        + "\r\n\r\n"
                        + body)
                    .getBytes(StandardCharsets.US_ASCII));
        assertThat(description.get().orElseThrow().graph().size()).isEqualTo(1);
      }

      var failure = CompletableFuture.supplyAsync(() -> describe(server, Duration.ofSeconds(5)));
      closeWithoutAnswer(server);
      closeWithoutAnswer(server);
      assertThatThrownBy(failure::get).hasCauseInstanceOf(SourceFailedException.class);
    }
  }

  private static void closeWithoutAnswer(ServerSocket server) throws IOException {
    try (Socket connection = server.accept()) {
      assertThat(connection.getInputStream().read()).isEqualTo('P');
    }
  }

  private static Optional<Description> describe(ServerSocket server, Duration timeout) {
    var repository =
        new SparqlEndpointRepository(
            new SparqlEndpointConfiguration(
                "store",
                Map.of(
                    AccessLevel.PUBLIC,
                    new SourceAccess(
                        URI.create("http://localhost:" + server.getLocalPort() + "/sparql"), null)),
                timeout,
                new PoolConfiguration(1, 0, Duration.ofSeconds(1)),
                Map.of(
                    "example.description",
                    new DescriptionQueries(
                        Map.of("default", List.of("CONSTRUCT WHERE { ?resource ?p ?o }")),
                        false,
                        DescriptionQueries.Fragments.NONE,
                        10,
                        List.of())),
                new PoolConfiguration(1, 0, Duration.ofSeconds(1)),
                Map.of()));
    var resource =
        new SpResource(
            "https://data.example.org/id/",
            "organisatie/",
            "42",
            "https://data.example.org/doc/organisatie/42",
            Map.of(),
            "example.description",
            List.of());
    return repository.findByResource(AccessLevel.PUBLIC, resource, new Profile("default"));
  }
}
