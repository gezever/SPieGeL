package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.SparqlQuery;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Story 3 of feature 011: nobody gets what was read at another level. Every answer of the data
 * source here says at which level it was read.
 */
class LevelsStayApartTest {

  private static final Node LEVEL = NodeFactory.createURI("https://example.org/ns/level");
  private static final Profile PROFILE = new Profile("default");
  private static final ResourceList LIST =
      new ResourceList(
          "https://example.org/ns/member",
          "https://data.example.org/list",
          "https://data.example.org/page/");
  private static final Map<String, AccessLevel> ROLES =
      Map.of(
          "a", AccessLevel.INTERNAL,
          "b", AccessLevel.CONFIDENTIAL,
          "c", AccessLevel.SECRET,
          "d", AccessLevel.TOP_SECRET);

  private final Map<CacheKey, CacheEntry> stored = new ConcurrentHashMap<>();
  private final AtomicInteger fetches = new AtomicInteger();
  private volatile Version version = new Version("0", Optional.empty());

  /** What happens before the data source answers. */
  private volatile Runnable beforeAnswer = () -> {};

  private final CachePort cache =
      new CachePort() {
        @Override
        public Optional<CacheEntry> find(CacheKey key) {
          return Optional.ofNullable(stored.get(key));
        }

        @Override
        public void store(CacheKey key, CacheEntry entry, Duration lifetime) {
          stored.put(key, entry);
        }
      };

  private final ResourceRepository resources =
      new ResourceRepository() {
        @Override
        public Optional<Description> findByResource(
            AccessLevel level, SpResource resource, Profile profile) {
          return Optional.of(new Description(readAt(level, List.of(resource.uri())), true));
        }

        @Override
        public Optional<Description> findPage(
            AccessLevel level, SpResource resource, ListPage page) {
          return Optional.of(new Description(readAt(level, List.of(resource.uri())), true));
        }
      };

  private Graph readAt(AccessLevel level, Iterable<String> subjects) {
    fetches.incrementAndGet();
    beforeAnswer.run();
    Graph graph = GraphMemFactory.createDefaultGraph();
    subjects.forEach(
        subject ->
            graph.add(
                NodeFactory.createURI(subject),
                LEVEL,
                NodeFactory.createLiteralString(level.name())));
    return graph;
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8})
  @DisplayName("AC-3.1 in any order of callers and questions, everybody gets their own level")
  void keepsLevelsApart(long seed) {
    Random random = new Random(seed);
    Map<String, AccessRules> endpoints =
        Map.of("one", rules(random), "two", rules(random), "three", AccessRules.PUBLIC_ONLY);
    var levels = new GetAccessLevelService(endpoints::get);
    var descriptions = new GetResourceService(resources, cache, endpoint -> version, levels);
    var labels =
        new GetLabelsService(
            (level, endpoint, terms) -> readAt(level, terms), cache, endpoint -> version, levels);

    int requests = 4_000;
    Set<AccessLevel> seen = new HashSet<>();
    for (int i = 0; i < requests; i++) {
      if (random.nextInt(500) == 0) {
        // Sometimes with a fixed lifetime, which has another way to tell versions
        version =
            new Version(
                String.valueOf(i),
                random.nextBoolean() ? Optional.empty() : Optional.of(Duration.ofHours(1)));
      }
      String endpoint = List.of("one", "two", "three").get(random.nextInt(3));
      SpResource resource = resource(endpoint, random.nextInt(3));
      UserContext caller = caller(random);
      AccessLevel expected = expected(caller, endpoints.get(endpoint));
      seen.add(expected);
      ListPage page = new ListPage(LIST, 1 + random.nextInt(2));
      List<Graph> answers = new ArrayList<>();
      switch (random.nextInt(5)) {
        case 0 ->
            answers.add(
                descriptions
                    .getResourceDescription(caller, resource, PROFILE)
                    .description()
                    .graph());
        case 1 -> answers.add(descriptions.getPage(caller, resource, page).description().graph());
        case 2 ->
            answers.add(
                labels
                    .getLabels(
                        caller,
                        endpoint,
                        new LinkedHashSet<>(List.of("x:" + random.nextInt(3), "x:3")))
                    .labels());
        case 3 ->
            descriptions
                .findKnownDescription(caller, resource, PROFILE)
                .flatMap(known -> known.stored())
                .ifPresent(known -> answers.add(known.graph()));
        default ->
            descriptions
                .findKnownPage(caller, resource, page)
                .flatMap(known -> known.stored())
                .ifPresent(known -> answers.add(known.graph()));
      }
      for (Graph answer : answers) {
        assertThat(levelsIn(answer)).as("request %d, %s", i, caller).containsExactly(expected);
      }
    }

    assertThat(seen).hasSizeGreaterThan(1);
    assertThat(fetches.get()).as("the cache is used").isLessThan(requests / 4);
  }

  @Test
  @DisplayName("AC-3.1 callers who ask at the same time share an answer only within one level")
  void sharesWithinLevel() throws Exception {
    AccessRules rules = new AccessRules(ROLES, Set.of(AccessLevel.PUBLIC, AccessLevel.INTERNAL));
    var service =
        new GetResourceService(
            resources, cache, endpoint -> version, new GetAccessLevelService(endpoint -> rules));
    CountDownLatch bothRead = new CountDownLatch(2);
    // Each of the two levels waits for the other. If they shared, that would never end
    beforeAnswer =
        () -> {
          bothRead.countDown();
          try {
            assertThat(bothRead.await(5, TimeUnit.SECONDS)).isTrue();
          } catch (InterruptedException e) {
            throw new IllegalStateException(e);
          }
        };

    List<CompletableFuture<Set<AccessLevel>>> answers = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      UserContext caller =
          i % 2 == 0 ? UserContext.ANONYMOUS : UserContext.of("caller" + i, Set.of("a"));
      answers.add(
          CompletableFuture.supplyAsync(
              () ->
                  levelsIn(
                      service
                          .getResourceDescription(caller, resource("one", 1), PROFILE)
                          .description()
                          .graph()),
              Thread::startVirtualThread));
    }

    for (int i = 0; i < answers.size(); i++) {
      assertThat(answers.get(i).get())
          .containsExactly(i % 2 == 0 ? AccessLevel.PUBLIC : AccessLevel.INTERNAL);
    }
    assertThat(fetches).hasValue(2);
  }

  @Test
  @DisplayName("AC-1.7 a query runs at the level of its caller")
  void runsQueryAtLevel() {
    AccessRules rules = new AccessRules(ROLES, Set.of(AccessLevel.PUBLIC, AccessLevel.SECRET));
    List<AccessLevel> used = new ArrayList<>();
    QueryRepository queries =
        (level, endpoint, query) -> {
          used.add(level);
          return null;
        };
    var service = new RunSparqlQueryService(queries, new GetAccessLevelService(endpoint -> rules));
    SparqlQuery query = new SparqlQuery("ASK {}", List.of(), List.of());

    service.prepare(UserContext.ANONYMOUS, "one", query);
    service.prepare(UserContext.of("x", Set.of("a")), "one", query);
    service.prepare(UserContext.of("x", Set.of("d")), "one", query);

    assertThat(used).containsExactly(AccessLevel.PUBLIC, AccessLevel.PUBLIC, AccessLevel.SECRET);
  }

  private static AccessRules rules(Random random) {
    Set<AccessLevel> available = new HashSet<>(Set.of(AccessLevel.PUBLIC, AccessLevel.INTERNAL));
    for (AccessLevel level : AccessLevel.values()) {
      if (random.nextBoolean()) {
        available.add(level);
      }
    }
    return new AccessRules(ROLES, available);
  }

  private static UserContext caller(Random random) {
    if (random.nextInt(3) == 0) {
      return UserContext.ANONYMOUS;
    }
    Set<String> roles = new HashSet<>();
    for (int i = random.nextInt(3); i > 0; i--) {
      roles.add(List.of("a", "b", "c", "d", "unknown").get(random.nextInt(5)));
    }
    return UserContext.of("caller" + random.nextInt(4), roles);
  }

  /** Works out the level in another way than the core does: from the highest level downwards. */
  private static AccessLevel expected(UserContext caller, AccessRules rules) {
    int granted = -1;
    for (String role : caller.roles()) {
      if (rules.levelsByRole().containsKey(role)) {
        granted = Math.max(granted, rules.levelsByRole().get(role).ordinal());
      }
    }
    for (int i = granted; i > 0; i--) {
      if (rules.available().contains(AccessLevel.values()[i])) {
        return AccessLevel.values()[i];
      }
    }
    return AccessLevel.PUBLIC;
  }

  private static Set<AccessLevel> levelsIn(Graph graph) {
    return graph
        .find(Node.ANY, LEVEL, Node.ANY)
        .mapWith(triple -> AccessLevel.valueOf(triple.getObject().getLiteralLexicalForm()))
        .toSet();
  }

  private static SpResource resource(String endpoint, int id) {
    return new SpResource(
        "https://data.example.org",
        "/id",
        String.valueOf(id),
        "https://data.example.org/doc/" + id,
        Map.of(),
        endpoint,
        List.of(LIST));
  }
}
