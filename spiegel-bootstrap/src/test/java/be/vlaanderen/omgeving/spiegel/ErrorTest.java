package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Problems.assertProblem;
import static be.vlaanderen.omgeving.spiegel.Problems.instance;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@DisplayName("Story 4: understand what went wrong")
class ErrorTest {

  private static final String CONFIGURATION =
      """
      spiegel:
        data-sources:
          store: { kind: sparql, url: "%s", timeout: 300ms }
        tenants:
          example:
            base: https://data.example.org
            default-data-source: store
            endpoints:
              thing: { kind: redirect, path: "/id/{concept}/{id}", location: "/doc/{concept}/{id}" }
              description: { kind: document, path: "/doc/{concept}/{id}", resource: "{base}/id/{concept}/{id}" }
              two:
                kind: document
                path: /two/{id}
                resource: "{base}/id/organisatie/{id}"
                profiles:
                  only:
                    queries:
                      - "CONSTRUCT { ?resource ?p ?o } WHERE { ?resource ?p ?o }"
                      - "CONSTRUCT { ?s ?second ?resource } WHERE { ?s ?second ?resource }"
              unusable:
                kind: document
                path: /unusable/{id}
                resource: "{base}/id/organisatie/{id}"
                profiles: { only: { queries: [ "CONSTRUCT { ?resource ?p 'about ?resource' } WHERE { ?resource ?p ?o }" ] } }
              refused:
                kind: document
                path: /refused/{id}
                resource: "{base}/id/organisatie/{id}"
                profiles: { only: { queries: [ "CONSTRUCT { ?resource ?p } WHERE nonsense" ] } }
      """;

  private static StubStore store;
  private static RunningSpiegel spiegel;
  private static ListAppender<ILoggingEvent> log;

  @BeforeAll
  static void start() {
    store = new StubStore(Rdf.PREFIXES + ":42 rdfs:label \"Forty-two\" . :7 ex:partner :42 .");
    spiegel = RunningSpiegel.start(CONFIGURATION.formatted(store.url()));
  }

  @AfterAll
  static void stop() {
    spiegel.close();
    store.close();
  }

  @BeforeEach
  void reset() {
    store.reset();
    // Again for every test, because starting another SPieGeL resets the logging system.
    log = new ListAppender<>();
    log.start();
    ((Logger) LoggerFactory.getLogger(RequestFilter.class)).addAppender(log);
  }

  @Test
  @DisplayName("AC-4.1: an error is a problem, whatever format the client asked for")
  void alwaysProblem() {
    assertProblem(spiegel.get("/doc/organisatie/999", "Accept", "text/turtle"), 404, "not-found");
    assertProblem(spiegel.get("/doc/organisatie/999.ttl"), 404, "not-found");
    assertProblem(spiegel.get("/unknown", "Accept", "text/html"), 404, "not-found");
  }

  @ParameterizedTest
  @CsvSource({"500, text/plain", "400, text/plain", "401, text/plain", "302, text/plain"})
  @DisplayName("AC-4.2, AC-4.5: a failing data source gives 502, without its message")
  void sourceError(int status, String contentType) {
    store.behave(exchange -> StubStore.send(exchange, status, contentType, StubStore.SECRET));

    assertSourceError("/doc/organisatie/42");
  }

  @ParameterizedTest
  @CsvSource({
    "text/html, <html>secret-internal-host</html>",
    "application/n-triples, secret-internal-host is no triple",
    "application/ld+json, {}",
    "nonsense, x"
  })
  @DisplayName("FR-4: a result that cannot be read gives 502")
  void unreadableResult(String contentType, String body) {
    store.behave(exchange -> StubStore.send(exchange, 200, contentType, body));

    assertSourceError("/doc/organisatie/42");
  }

  @Test
  @DisplayName("AC-4.2: a data source that breaks off, or cannot be reached, gives 502")
  void unreachable() {
    store.behave(
        exchange -> {
          exchange.getResponseHeaders().set("Content-Type", "application/n-triples");
          exchange.sendResponseHeaders(200, 1000);
          exchange.getResponseBody().write("# only the start".getBytes());
        });
    assertSourceError("/doc/organisatie/42");

    try (var unconnected =
        RunningSpiegel.start(CONFIGURATION.formatted("http://127.0.0.1:1/sparql"))) {
      assertProblem(unconnected.get("/doc/organisatie/42"), 502, "source-error");
      assertThat(unconnected.get("/id/organisatie/42").statusCode())
          .as("redirects do not depend on the data source")
          .isEqualTo(303);
    }
  }

  @Test
  @DisplayName("AC-4.3, AC-4.5: a data source that does not answer in time gives 504")
  void timeout() {
    store.behave(exchange -> pause());

    assertProblem(spiegel.get("/doc/organisatie/42"), 504, "source-timeout");
  }

  @Test
  @DisplayName("FR-4: a result in RDF/XML with an unknown encoding gives 502")
  void unknownEncoding() {
    store.behave(
        exchange ->
            StubStore.send(
                exchange,
                200,
                "application/rdf+xml",
                "<?xml version=\"1.0\" encoding=\"nonsense\"?><x/>"));

    assertSourceError("/doc/organisatie/42");
  }

  @Test
  @DisplayName("A connection that the data source closes before it answers is tried once more")
  void triesClosedConnectionAgain() {
    store.behave(
        exchange -> {
          if (store.queries().size() == 1) {
            exchange.close();
          } else {
            StubStore.send(exchange, 200, "text/turtle", "<x:s> <x:p> <x:o> .");
          }
        });

    assertThat(spiegel.get("/doc/organisatie/42").statusCode()).isEqualTo(200);
    assertThat(store.queries()).hasSize(2);

    store.reset();
    store.behave(HttpExchange::close);

    assertSourceError("/doc/organisatie/42");
    assertThat(store.queries()).hasSize(2);
  }

  @Test
  @DisplayName("AC-4.3: after the time-out, the request to the data source is broken off")
  void breaksOffAfterTimeout() {
    AtomicBoolean brokenOff = new AtomicBoolean();
    store.behave(
        exchange -> {
          exchange.sendResponseHeaders(200, 0);
          try {
            while (true) {
              exchange.getResponseBody().write(new byte[8192]);
              exchange.getResponseBody().flush();
              Thread.sleep(20);
            }
          } catch (IOException e) {
            brokenOff.set(true);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });

    assertProblem(spiegel.get("/doc/organisatie/42"), 504, "source-timeout");
    await().untilTrue(brokenOff);
  }

  @Test
  @DisplayName("AC-4.3: the time-out also covers an answer that starts but does not finish")
  void timeoutWhileAnswering() {
    store.behave(
        exchange -> {
          exchange.getResponseHeaders().set("Content-Type", "application/n-triples");
          exchange.sendResponseHeaders(200, 0);
          exchange.getResponseBody().write("# started\n".getBytes());
          exchange.getResponseBody().flush();
          pause();
        });

    assertProblem(spiegel.get("/doc/organisatie/42"), 504, "source-timeout");
  }

  @Test
  @DisplayName("AC-4.4: one failing query of two gives 502, never a partial description")
  void noPartialDescription() {
    assertThat(spiegel.get("/two/42").statusCode()).isEqualTo(200);

    store.failFor("?second");

    assertSourceError("/two/42");
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE", "OPTIONS"})
  @DisplayName("AC-4.6: another method gives 405 with Allow")
  void methodNotAllowed(String method) {
    for (String path : List.of("/id/organisatie/42", "/doc/organisatie/42", "/doc/a/b.ttl")) {
      var response = spiegel.send(method, path);

      assertProblem(response, 405, "method-not-allowed");
      assertThat(response.headers().firstValue("Allow")).hasValue("GET, HEAD");
    }
    assertProblem(spiegel.send(method, "/unknown"), 404, "not-found");
    assertThat(store.queries()).isEmpty();
  }

  @Test
  @DisplayName("AC-4.6: a preflight request is answered like any other method")
  void preflight() {
    var response =
        spiegel.send(
            "OPTIONS",
            "/doc/organisatie/42",
            "Origin",
            "https://app.example",
            "Access-Control-Request-Method",
            "GET");

    assertProblem(response, 405, "method-not-allowed");
  }

  @Test
  @DisplayName("AC-4.1, AC-4.6: an error that the servlet container finds is a problem too")
  void containerError() {
    assertProblem(spiegel.send("TRACE", "/doc/organisatie/42"), 405, "method-not-allowed");
  }

  @Test
  @DisplayName("AC-4.7: exactly one log entry has the identifier, with the status and duration")
  void logsOnce() {
    var response = spiegel.get("/doc/organisatie/999?name=Jan&_format=ttl");

    assertThat(entry())
        .contains(instance(response))
        .contains("status=404")
        .containsPattern("duration_ms=\\d+")
        .contains("endpoint=example/description")
        .contains("query=name&_format=ttl")
        .doesNotContain("Jan")
        .doesNotContain("127.0.0.1");
  }

  @Test
  @DisplayName("AC-4.8: an unexpected failure gives 500 without any detail")
  void internalError() {
    try (var broken =
        RunningSpiegel.start(
            new Class<?>[] {BrokenUseCase.class}, CONFIGURATION.formatted(store.url()))) {
      var response = broken.get("/doc/organisatie/42");

      assertProblem(response, 500, "internal-error");
      assertThat(response.body()).doesNotContain("detail").doesNotContain("secret");
      assertThat(broken.get("/id/organisatie/42").statusCode()).isEqualTo(303);
    }
  }

  /** Not annotated, so that component scanning leaves it alone in the other tests. */
  static class BrokenUseCase {
    @Bean
    @Primary
    GetResourceUseCase broken() {
      return (caller, resource, profile) -> {
        throw new IllegalStateException("secret");
      };
    }
  }

  @Test
  @DisplayName("AC-4.9: a query that SPieGeL cannot use gives 500, and the log names the endpoint")
  void unusableQuery() {
    var response = spiegel.get("/unusable/42");

    assertProblem(response, 500, "internal-error");
    assertThat(response.body()).doesNotContain("CONSTRUCT");
    assertThat(store.queries()).isEmpty();
    assertThat(entry()).contains("endpoint=example/unusable").doesNotContain("CONSTRUCT");
  }

  @Test
  @DisplayName("AC-4.9: a query that the data source refuses gives 502, and the log names it")
  void refusedQuery() {
    assertSourceError("/refused/42");
    assertThat(entry())
        .contains("endpoint=example/refused")
        .contains("reason=The data source store answered with status 400");
  }

  private static void assertSourceError(String path) {
    var response = spiegel.get(path);
    assertProblem(response, 502, "source-error");
    assertThat(response.body())
        .doesNotContain("secret")
        .doesNotContain("CONSTRUCT")
        .doesNotContain("detail");
    await().until(() -> entries().stream().anyMatch(entry -> entry.contains(instance(response))));
    assertThat(entries())
        .allSatisfy(entry -> assertThat(entry).doesNotContain("secret", "CONSTRUCT"));
  }

  /** The one log entry of the test. It is written just after the response has been sent. */
  private static String entry() {
    await().until(() -> !entries().isEmpty());
    assertThat(entries()).hasSize(1);
    return entries().getFirst();
  }

  private static List<String> entries() {
    return log.list.stream()
        .map(
            event ->
                event.getFormattedMessage()
                    + event.getKeyValuePairs().stream()
                        .map(pair -> " " + pair.key + "=" + pair.value)
                        .collect(Collectors.joining())
                    + (event.getThrowableProxy() == null
                        ? ""
                        : " " + event.getThrowableProxy().getMessage()))
        .toList();
  }

  private static void pause() {
    try {
      Thread.sleep(1500);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
