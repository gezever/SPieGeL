package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.CallerQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.Fragments;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.DataVersionReader;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepository;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlQueryRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** FR-2 of feature 011: every question about a level goes out with the account of that level. */
class LevelsOfDataSourceTest {

  private static final String ENDPOINT = "example.x";
  private static final String MEMBER = "https://example.org/ns/member";
  private static final ResourceList LIST =
      new ResourceList(MEMBER, "https://data.example.org/list", "https://data.example.org/page/");
  private static final SpResource RESOURCE =
      new SpResource(
          "https://data.example.org",
          "/id",
          "1",
          "https://data.example.org/doc/1",
          Map.of(),
          ENDPOINT,
          List.of(LIST));

  private final StubSparqlEndpoint store = new StubSparqlEndpoint();
  private final List<String> accounts = new CopyOnWriteArrayList<>();

  @ParameterizedTest
  @EnumSource(
      value = AccessLevel.class,
      names = {"PUBLIC", "INTERNAL", "SECRET"})
  @DisplayName("AC-1.1, AC-1.6, AC-1.7 each kind of question has the account of its level")
  void usesAccountOfLevel(AccessLevel level) {
    answerWith("application/n-triples", "<https://data.example.org/id/1> <" + MEMBER + "> <x:y> .");
    var resources = new SparqlEndpointRepository(configuration(5));

    resources.findByResource(level, RESOURCE, new Profile("default"));
    // A description with a list asks several things
    assertThat(accounts).hasSizeGreaterThan(1);
    resources.findPage(level, RESOURCE, new ListPage(LIST, 1));
    resources.findLabels(level, ENDPOINT, List.of(MEMBER));
    new SparqlQueryRepository(configuration(5))
        .prepare(
            level, ENDPOINT, new SparqlQuery("CONSTRUCT WHERE { ?s ?p ?o }", List.of(), List.of()))
        .run();

    assertThat(accounts).hasSizeGreaterThan(4).containsOnly(account(level).basicAuthorisation());
  }

  @Test
  @DisplayName("A level that the data source does not have is not replaced by another one")
  void refusesOtherLevel() {
    var resources = new SparqlEndpointRepository(configuration(5));
    var queries = new SparqlQueryRepository(configuration(5));
    Profile profile = new Profile("default");
    ListPage page = new ListPage(LIST, 1);
    SparqlQuery query = new SparqlQuery("ASK {}", List.of(), List.of());
    List<String> terms = List.of(MEMBER);
    AccessLevel level = AccessLevel.CONFIDENTIAL;
    answerWith("application/n-triples", "");

    List<Runnable> questions =
        List.of(
            () -> resources.findByResource(level, RESOURCE, profile),
            () -> resources.findPage(level, RESOURCE, page),
            () -> resources.findLabels(level, ENDPOINT, terms),
            () -> queries.prepare(level, ENDPOINT, query));
    assertThat(questions)
        .allSatisfy(
            question ->
                assertThatThrownBy(question::run)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("'confidential'"));
    assertThat(accounts).isEmpty();
  }

  @Test
  @DisplayName("AC-3.1 the store refuses the account of a level: an error, and no other account")
  void failsWithoutFallback() {
    store.setScript(
        exchange -> {
          accounts.add(exchange.getRequestHeaders().getFirst("Authorization"));
          StubSparqlEndpoint.answer(exchange, 401, "text/plain", new byte[0]);
        });
    var resources = new SparqlEndpointRepository(configuration(5));
    Profile profile = new Profile("default");

    assertThatThrownBy(() -> resources.findByResource(AccessLevel.SECRET, RESOURCE, profile))
        .isInstanceOf(SourceFailedException.class)
        .hasMessageContaining("'store' (level 'secret')")
        .hasMessageContaining("401")
        .hasMessageNotContaining("pw-");
    assertThat(accounts).containsOnly(account(AccessLevel.SECRET).basicAuthorisation());
  }

  @Test
  @DisplayName("The levels of a data source share its places")
  void sharesPool() {
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch gate = new CountDownLatch(1);
    HttpHandler slow =
        exchange -> {
          arrived.countDown();
          try {
            gate.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          answer(exchange, "application/n-triples", "");
        };
    store.setScript(slow);
    var resources = new SparqlEndpointRepository(configuration(1));
    List<String> terms = List.of(MEMBER);

    var first =
        CompletableFuture.runAsync(() -> resources.findLabels(AccessLevel.PUBLIC, ENDPOINT, terms));
    await(arrived);
    assertThatThrownBy(() -> resources.findLabels(AccessLevel.SECRET, ENDPOINT, terms))
        .isInstanceOf(SourceOverloadedException.class);
    gate.countDown();
    first.join();
  }

  @Test
  @DisplayName("The version of the data is read with the account of the public level")
  void readsVersionAsPublic() {
    answerWith(
        "application/sparql-results+json",
        "{\"head\":{\"vars\":[\"v\"]},\"results\":{\"bindings\":[{\"v\":"
            + "{\"type\":\"literal\",\"value\":\"7\"}}]}}");

    assertThat(new DataVersionReader(configuration(1), "example", "SELECT").read()).isEqualTo("7");
    assertThat(accounts).containsExactly(account(AccessLevel.PUBLIC).basicAuthorisation());
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  private void answerWith(String type, String body) {
    store.setScript(exchange -> answer(exchange, type, body));
  }

  private void answer(HttpExchange exchange, String type, String body) throws IOException {
    accounts.add(exchange.getRequestHeaders().getFirst("Authorization"));
    StubSparqlEndpoint.answer(exchange, 200, type, body.getBytes());
  }

  private static Credentials account(AccessLevel level) {
    return new Credentials(level.id(), "pw-" + level.id());
  }

  private SparqlEndpointConfiguration configuration(int places) {
    URI url = URI.create(store.base() + "/scripted");
    PoolConfiguration pool = new PoolConfiguration(places, 0, Duration.ofSeconds(1));
    Map<AccessLevel, SourceAccess> levels = new HashMap<>();
    Arrays.asList(AccessLevel.PUBLIC, AccessLevel.INTERNAL, AccessLevel.SECRET)
        .forEach(level -> levels.put(level, new SourceAccess(url, account(level))));
    DescriptionQueries queries =
        new DescriptionQueries(
            Map.of("default", DescriptionQueries.SHIPPED),
            true,
            Fragments.NONE,
            100,
            List.of(new LargeProperty("ex", "https://example.org/ns/", "member", 3)));
    return new SparqlEndpointConfiguration(
        "store",
        levels,
        Duration.ofSeconds(5),
        pool,
        Map.of(ENDPOINT, queries),
        pool,
        Map.of(ENDPOINT, new CallerQueries(Map.of(), 100)));
  }
}
