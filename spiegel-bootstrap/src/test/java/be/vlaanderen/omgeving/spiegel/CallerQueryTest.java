package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.CallerQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlQueryRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.PreparedQuery;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Rows;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Triples;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Truth;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException.Reason;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.jena.graph.Node;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs the queries of callers on a data source, without the web around it (feature 008). */
class CallerQueryTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final String JSON = "application/sparql-results+json";
  private static final int LIMIT = 3;
  private static final String HEAD = "{\"head\":{\"vars\":[\"n\"]},\"results\":{\"bindings\":[";

  @BeforeEach
  void forget() {
    STORE.queries().clear();
    STORE.forms().clear();
  }

  @Test
  @DisplayName("AC-1.2 rows keep their order and duplicates, and values what they are")
  void readsRows() {
    Rows rows =
        (Rows)
            run(
                "/sparql",
                """
                SELECT ?v ?empty { VALUES ?v { "b"@nl 1 "b"@nl } }""");

    assertThat(rows.variables()).containsExactly("v", "empty");
    assertThat(rows.rows()).hasSize(3).allSatisfy(row -> assertThat(row.get(1)).isNull());
    assertThat(rows.rows().get(0)).isEqualTo(rows.rows().get(2));
    assertThat(rows.rows().get(0).get(0).getLiteralLanguage()).isEqualTo("nl");
    assertThat(rows.rows().get(1).get(0).getLiteralValue()).isEqualTo(1);
    assertThat(rows.complete()).isTrue();
  }

  @Test
  @DisplayName("AC-1.2 an ASK gives a truth value")
  void readsTruth() {
    assertThat(run("/sparql", "ASK { FILTER(1 = 1) }")).isEqualTo(new Truth(true));
    assertThat(run("/sparql", "ASK { FILTER(1 = 2) }")).isEqualTo(new Truth(false));
  }

  @Test
  @DisplayName("AC-1.2, AC-1.4 a graph has the prefixes that its query uses")
  void readsGraph() {
    Triples triples =
        (Triples)
            run(
                "/sparql",
                "PREFIX own: <urn:own:> PREFIX unused: <urn:u:> CONSTRUCT { own:a ex:b 1 } { }");

    assertThat(triples.size()).isEqualTo(1);
    assertThat(triples.complete()).isTrue();
    assertThat(triples.graph().getPrefixMapping().getNsPrefixMap())
        .containsOnly(Map.entry("own", "urn:own:"), Map.entry("ex", "https://example.org/ns/"));
    assertThat(STORE.queries())
        .containsExactly(
            "PREFIX own: <urn:own:> PREFIX unused: <urn:u:> "
                + "PREFIX ex: <https://example.org/ns/> CONSTRUCT { own:a ex:b 1 } { }");
  }

  @Test
  @DisplayName("AC-1.3 the data source gets the graphs of the protocol")
  void passesGraphsOn() {
    repository("/sparql")
        .prepare(
            AccessLevel.PUBLIC,
            "x.sparql",
            new SparqlQuery(
                "ASK { }", List.of("urn:a&query=x", "urn:b"), List.of("https://example.org/é")))
        .run();

    assertThat(STORE.forms())
        .singleElement()
        .satisfies(
            form ->
                assertThat(URLDecoder.decode(form.replace("%26", "[and]"), StandardCharsets.UTF_8))
                    .isEqualTo(
                        "query=ASK { }&default-graph-uri=urn:a[and]query=x&default-graph-uri=urn:b"
                            + "&named-graph-uri=https://example.org/é"));
  }

  @ParameterizedTest
  @CsvSource({"0, true", "1, true", "3, true", "4, false", "5000, false"})
  @DisplayName("AC-3.1, AC-3.2 a result ends at the limit, and says so only if there was more")
  void stopsAtTheLimit(int size, boolean complete) {
    StringBuilder values = new StringBuilder();
    for (int i = 0; i < size; i++) {
      values.append(i).append(' ');
    }

    QueryResult rows = run("/sparql", "SELECT ?n { VALUES ?n { " + values + "} }");
    QueryResult triples =
        run("/sparql", "CONSTRUCT { <a:a> <a:n> ?n } { VALUES ?n { " + values + "} }");

    assertThat(rows.size()).isEqualTo(Math.min(size, LIMIT));
    assertThat(rows.complete()).isEqualTo(complete);
    assertThat(triples.size()).isEqualTo(Math.min(size, LIMIT));
    assertThat(triples.complete()).isEqualTo(complete);
  }

  @ParameterizedTest
  @CsvSource({"1, false", "2, true", "20, true", "'', true", "many, true"})
  @DisplayName(
      "AC-3.1 a table that the data source itself cut off, as Virtuoso does, is incomplete")
  void recognisesLimitOfSource(String limit, boolean complete) {
    byte[] table = (HEAD + row("1") + "]}}").getBytes(StandardCharsets.UTF_8);
    STORE.setScript(
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", JSON);
          exchange.getResponseHeaders().add("X-SPARQL-MaxRows", limit);
          exchange.sendResponseHeaders(200, table.length);
          exchange.getResponseBody().write(table);
          exchange.close();
        });

    QueryResult rows = run("/scripted", "SELECT ?n { }");

    assertThat(rows.size()).isEqualTo(1);
    assertThat(rows.complete()).isEqualTo(complete);
  }

  @Test
  @DisplayName("AC-1.2 a column that the data source names twice is there once")
  void readsColumnsOnce() {
    STORE.setScript(
        200,
        JSON,
        HEAD.replace("[\"n\"]", "[\"n\",\"m\",\"n\"]") + row("1") + "," + row("2") + "]}}");

    QueryResult.Rows rows = (QueryResult.Rows) run("/scripted", "SELECT ?n ?m ?n { }");

    assertThat(rows.variables()).containsExactly("n", "m");
    assertThat(rows.rows()).hasSize(2).allSatisfy(row -> assertThat(row).hasSize(2));
  }

  @Test
  @DisplayName("AC-3.3 a result that is too large ends after its last whole result")
  void stopsAtTheSize() {
    String text = "x".repeat(9_000_000);
    STORE.setScript(200, JSON, HEAD + row(text) + "," + row(text) + "," + row(text) + "]}}");
    QueryResult rows = run("/scripted", "SELECT ?n { }");
    STORE.setScript(200, "text/turtle", ("<a:a> <a:b> 1, '" + text + "', 3, '" + text + "', 5 ."));
    QueryResult triples = run("/scripted", "CONSTRUCT { ?s ?p ?o } { ?s ?p ?o }");

    assertThat(rows.size()).isEqualTo(2);
    assertThat(rows.complete()).isFalse();
    // The third has been read, and after it the size is reached before the limit
    assertThat(triples.size()).isEqualTo(3);
    assertThat(triples.complete()).isFalse();
  }

  @Test
  @DisplayName("AC-3.3 a result of exactly the highest size is complete")
  void takesTheHighestSize() {
    String without = HEAD + row("") + "]}}";
    STORE.setScript(200, JSON, HEAD + row("x".repeat(20_000_000 - without.length())) + "]}}");
    assertThat(run("/scripted", "SELECT ?n { }").complete()).isTrue();

    STORE.setScript(200, JSON, HEAD + row("x".repeat(20_000_001 - without.length())) + "]}}");
    assertThat(run("/scripted", "SELECT ?n { }").complete()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "#",
        ",",
        "]",
        "]}",
        "\n##  Query cancelled due to timeout during execution   ##\n",
        "]}} {}"
      })
  @DisplayName("AC-3.4 a table that does not end as it should is a failure")
  void refusesBrokenTables(String end) {
    STORE.setScript(200, JSON, HEAD + row("secret") + end);
    if (end.equals("]}} {}")) {
      // Whole, with something after it that no result can come from
      assertThat(run("/scripted", "SELECT ?n { }").size()).isEqualTo(1);
    } else {
      assertFailure("/scripted", "SELECT ?n { }");
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "text/turtle | <a:a> <a:b> 1 . <a:secret> <a:b>",
        "application/rdf+xml | <rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>",
        "text/html | <html>secret</html>",
        "application/ld+json | {}"
      })
  @DisplayName("AC-3.4 a graph that breaks off, or is none, is a failure")
  void refusesBrokenGraphs(String type, String body) {
    STORE.setScript(200, type, body);
    assertFailure("/scripted", "CONSTRUCT { ?s ?p ?o } { ?s ?p ?o }");
  }

  @Test
  @DisplayName("AC-3.4 a connection that is closed halfway is a failure")
  void refusesLostConnections() {
    STORE.setScript(
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "application/n-triples");
          exchange.sendResponseHeaders(200, 1_000);
          exchange.getResponseBody().write("<a:a> <a:b> <a:c> .\n".getBytes());
          exchange.getResponseBody().flush();
          throw new IOException("gone");
        });
    assertFailure("/scripted", "CONSTRUCT { ?s ?p ?o } { ?s ?p ?o }");
  }

  @ParameterizedTest
  @ValueSource(ints = {206, 307, 401, 404, 500, 503})
  @DisplayName("AC-3.5, AC-4.3 any other status is a failure, also that of a part")
  void refusesOtherStatuses(int status) {
    STORE.setScript(status, JSON, HEAD + row("secret") + "]}}");
    assertFailure("/scripted", "SELECT ?n { }");
  }

  @Test
  @DisplayName("AC-4.3 a query that the data source refuses is an invalid query")
  void tellsRefusedQueries() {
    STORE.setScript(400, "text/plain", "secret");

    assertThatThrownBy(() -> run("/scripted", "SELECT ?n { }"))
        .isInstanceOfSatisfying(
            InvalidQueryException.class,
            e -> assertThat(e.reason()).isEqualTo(Reason.REFUSED_BY_SOURCE))
        .hasMessageNotContaining("secret");
  }

  @Test
  @DisplayName("AC-4.4, AC-3.4 the time-out also counts for an answer that stops halfway")
  void stopsInTime() {
    long start = System.nanoTime();
    assertThatThrownBy(() -> run("/stalling", "CONSTRUCT { ?s ?p ?o } { ?s ?p ?o }"))
        .isInstanceOf(SourceTimeoutException.class);
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
  }

  @Test
  @DisplayName("AC-5.5 without a place, a query is refused")
  void boundsQueries() {
    SparqlQueryRepository repository = repository("/scripted");
    List<OutputStream> open = new CopyOnWriteArrayList<>();
    STORE.setScript(
        exchange -> {
          open.add(exchange.getResponseBody());
          await().until(open::isEmpty);
          StubSparqlEndpoint.answer(
              exchange, 200, JSON, "{\"head\":{},\"boolean\":true}".getBytes());
        });
    CompletableFuture<QueryResult> first =
        CompletableFuture.supplyAsync(prepare(repository, "ASK { }")::run);
    await().until(() -> !open.isEmpty());

    assertThatThrownBy(prepare(repository, "ASK { }")::run)
        .isInstanceOf(SourceOverloadedException.class);
    STORE.setScript(200, JSON, "{\"head\":{},\"boolean\":true}");
    open.clear();
    assertThat(first.join()).isEqualTo(new Truth(true));
    assertThat(prepare(repository, "ASK { }").run()).isEqualTo(new Truth(true));
  }

  @Test
  @DisplayName("Names in the answer do not show where SPieGeL or the data source is")
  void keepsRelativeNames() {
    STORE.setScript(200, "text/turtle", "<x> <a:b> <y> .");

    Triples triples = (Triples) run("/scripted", "CONSTRUCT { ?s ?p ?o } { ?s ?p ?o }");

    assertThat(triples.graph().find().next().getSubject()).extracting(Node::getURI).isEqualTo("x");
  }

  private static String row(String value) {
    return "{\"n\":{\"type\":\"literal\",\"value\":\"" + value + "\"}}";
  }

  private static void assertFailure(String path, String query) {
    assertThatThrownBy(() -> run(path, query))
        .isExactlyInstanceOf(SourceFailedException.class)
        .hasMessageStartingWith("Data source 'store' failed for a query of endpoint 'x.sparql': ")
        .hasMessageNotContainingAny("secret", "?n", "?s");
  }

  private static QueryResult run(String path, String query) {
    return prepare(repository(path), query).run();
  }

  private static PreparedQuery prepare(SparqlQueryRepository repository, String query) {
    return repository.prepare(
        AccessLevel.PUBLIC, "x.sparql", new SparqlQuery(query, List.of(), List.of()));
  }

  private static SparqlQueryRepository repository(String path) {
    PoolConfiguration pool = new PoolConfiguration(1, 0, Duration.ofMillis(100));
    return new SparqlQueryRepository(
        new SparqlEndpointConfiguration(
            "store",
            Map.of(AccessLevel.PUBLIC, new SourceAccess(URI.create(STORE.base() + path), null)),
            Duration.ofSeconds(1),
            pool,
            Map.of(),
            pool,
            Map.of(
                "x.sparql",
                new CallerQueries(
                    Map.of("ex", "https://example.org/ns/", "not a prefix", "urn:x:"), LIMIT))));
  }
}
