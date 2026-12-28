package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.DescribedResource;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.KnownDescription;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Hydra;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * Application service that implements {@link GetResourceUseCase}.
 *
 * <p>The description is what the {@link ResourceRepository} returns, whatever that holds (ADR
 * 0032). This service only adds the links between the resource and its document (FR-URI-07), the
 * links to its lists (ADR 0015), and the mark of an incomplete description (ADR 0033). A page of a
 * list is fetched and stored in the same way.
 *
 * <p>It fetches a description once per version (ADR 0020), also when several requests need it at
 * the same time. That there is nothing about a resource is stored as well; a failure never is. The
 * cache is an aid: when it fails, the description is fetched.
 */
@Slf4j
public class GetResourceService implements GetResourceUseCase {

  private static final String FOAF = "http://xmlns.com/foaf/0.1/";
  private static final Node PRIMARY_TOPIC = NodeFactory.createURI(FOAF + "primaryTopic");
  private static final Node PAGE = NodeFactory.createURI(FOAF + "page");

  private static final Node TYPE =
      NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
  private static final Node INCOMPLETE = NodeFactory.createURI(Description.INCOMPLETE);

  private static final Duration NO_END = ChronoUnit.FOREVER.getDuration();

  private final ResourceRepository resourceRepository;
  private final CachePort cache;
  private final VersionPort versions;

  /** What is being fetched now, for the other requests that need it. */
  private final ConcurrentMap<CacheKey, CompletableFuture<Outcome>> inProgress =
      new ConcurrentHashMap<>();

  public GetResourceService(
      ResourceRepository resourceRepository, CachePort cache, VersionPort versions) {
    this.resourceRepository = Objects.requireNonNull(resourceRepository, "resourceRepository");
    this.cache = Objects.requireNonNull(cache, "cache");
    this.versions = Objects.requireNonNull(versions, "versions");
  }

  private record Outcome(CacheEntry entry, boolean fromCache) {}

  @Override
  public Optional<KnownDescription> findKnownDescription(
      UserContext userContext, SpResource resource, Profile profile) {
    return findKnown(userContext, resource, version -> key(resource, profile, version));
  }

  @Override
  public Optional<KnownDescription> findKnownPage(
      UserContext userContext, SpResource resource, ListPage page) {
    return findKnown(userContext, resource, version -> key(resource, page, version));
  }

  private Optional<KnownDescription> findKnown(
      UserContext userContext, SpResource resource, Function<Version, CacheKey> key) {
    if (!UserContext.ANONYMOUS.equals(userContext)) {
      return Optional.empty();
    }
    Version version = versions.current(resource.endpoint());
    Optional<Outcome> stored = find(key.apply(version));
    if (stored.isPresent()) {
      CacheEntry entry = stored.get().entry();
      return entry
          .description()
          .map(description -> new KnownDescription(entry.version(), Optional.of(description)));
    }
    return version.lifetime().isPresent()
        ? Optional.empty()
        : Optional.of(new KnownDescription(version.value(), Optional.empty()));
  }

  @Override
  public DescribedResource getResourceDescription(
      UserContext userContext, SpResource resource, Profile profile) {
    return get(
        userContext,
        resource,
        version -> key(resource, profile, version),
        () ->
            resourceRepository
                .findByResource(userContext, resource, profile)
                .filter(found -> !found.graph().isEmpty())
                .map(found -> complete(found, resource)));
  }

  @Override
  public DescribedResource getPage(UserContext userContext, SpResource resource, ListPage page) {
    return get(
        userContext,
        resource,
        version -> key(resource, page, version),
        () ->
            resourceRepository
                .findPage(userContext, resource, page)
                .map(found -> completePage(found, resource, page)));
  }

  private DescribedResource get(
      UserContext userContext,
      SpResource resource,
      Function<Version, CacheKey> key,
      Supplier<Optional<Description>> source) {
    Outcome outcome = outcome(userContext, resource, key, source);
    return outcome
        .entry()
        .description()
        .map(
            description ->
                new DescribedResource(description, outcome.entry().version(), outcome.fromCache()))
        .orElseThrow(() -> new ResourceNotFoundException(resource, outcome.fromCache()));
  }

  private Outcome outcome(
      UserContext userContext,
      SpResource resource,
      Function<Version, CacheKey> keyOf,
      Supplier<Optional<Description>> source) {
    Version version = versions.current(resource.endpoint());
    Supplier<CacheEntry> entry = () -> fetch(source, version);
    if (!UserContext.ANONYMOUS.equals(userContext)) {
      // What this caller may see is not known here (open question 44), so it is not shared.
      return new Outcome(entry.get(), false);
    }
    CacheKey key = keyOf.apply(version);
    return find(key).orElseGet(() -> fetchOnce(key, version.lifetime().orElse(NO_END), entry));
  }

  private static CacheKey key(SpResource resource, Profile profile, Version version) {
    return key(resource, profile.name(), null, version);
  }

  private static CacheKey key(SpResource resource, ListPage page, Version version) {
    return key(resource, null, page.uri(), version);
  }

  private static CacheKey key(
      SpResource resource, String profile, String pageUri, Version version) {
    return new CacheKey(
        resource.endpoint(),
        resource.uri(),
        resource.documentUri(),
        profile,
        pageUri,
        AccessLevel.PUBLIC,
        version.value());
  }

  /** Fetches and stores an entry, or waits for the request that is already doing so. */
  private Outcome fetchOnce(CacheKey key, Duration lifetime, Supplier<CacheEntry> source) {
    CompletableFuture<Outcome> own = new CompletableFuture<>();
    CompletableFuture<Outcome> other = inProgress.putIfAbsent(key, own);
    if (other != null) {
      return waitFor(other);
    }
    try {
      // Another request may have stored it after this one looked
      Outcome outcome = find(key).orElseGet(() -> new Outcome(source.get(), false));
      if (!outcome.fromCache()) {
        store(key, outcome.entry(), lifetime);
      }
      own.complete(outcome);
      return outcome;
    } catch (RuntimeException | Error e) {
      own.completeExceptionally(e);
      throw e;
    } finally {
      inProgress.remove(key);
    }
  }

  /** The data source has a time-out, so this wait has an end. */
  private static Outcome waitFor(CompletableFuture<Outcome> other) {
    try {
      return other.join();
    } catch (CompletionException e) {
      switch (e.getCause()) {
        case RuntimeException failure -> throw failure;
        case Error failure -> throw failure;
        default -> throw e;
      }
    }
  }

  private Optional<Outcome> find(CacheKey key) {
    try {
      return cache.find(key).map(entry -> new Outcome(entry, true));
    } catch (RuntimeException e) {
      log.warn("The cache cannot be read", e);
      return Optional.empty();
    }
  }

  private void store(CacheKey key, CacheEntry entry, Duration lifetime) {
    try {
      cache.store(key, entry, lifetime);
    } catch (RuntimeException e) {
      log.warn("The cache cannot be written", e);
    }
  }

  private static CacheEntry fetch(Supplier<Optional<Description>> source, Version version) {
    // Without a version of the data, only the moment tells one description from the next.
    String own =
        version.lifetime().isPresent() ? version.value() + " " + Instant.now() : version.value();
    return new CacheEntry(source.get(), own);
  }

  /** Adds what the core knows of a description. After that, nobody can change it. */
  private static Description complete(Description description, SpResource resource) {
    Graph graph = description.graph();
    Node document = NodeFactory.createURI(resource.documentUri());
    Node thing = NodeFactory.createURI(resource.uri());
    if (!resource.uri().equals(resource.documentUri())) {
      graph.add(document, PRIMARY_TOPIC, thing);
      graph.add(thing, PAGE, document);
    }
    for (ResourceList list : resource.lists()) {
      if (description.continued().contains(list.property())) {
        graph.add(thing, uri(Hydra.COLLECTION), addList(graph, thing, list));
      }
    }
    return finish(description, document);
  }

  /** Adds the list to a page, and the links to the pages next to it. */
  private static Description completePage(
      Description description, SpResource resource, ListPage page) {
    Graph graph = description.graph();
    ResourceList list = page.list();
    Node thing = NodeFactory.createURI(resource.uri());
    List<Triple> members = graph.find(thing, uri(list.property()), Node.ANY).toList();
    Node collection = addList(graph, thing, list);
    for (Triple member : members) {
      if (member.getObject().isURI()) {
        graph.add(collection, uri(Hydra.MEMBER), member.getObject());
      }
    }
    Node view = uri(page.uri());
    graph.add(collection, uri(Hydra.VIEW), view);
    graph.add(view, TYPE, uri(Hydra.PAGE_CLASS));
    graph.add(view, uri(Hydra.FIRST), uri(list.pageUri(1)));
    if (page.number() > 1) {
      graph.add(view, uri(Hydra.PREVIOUS), uri(list.pageUri(page.number() - 1)));
    }
    if (description.continued().contains(list.property())) {
      graph.add(view, uri(Hydra.NEXT), uri(list.pageUri(page.number() + 1)));
    }
    return finish(description, view);
  }

  /** Adds a list and what its members have in common, because a resource can have several lists. */
  private static Node addList(Graph graph, Node resource, ResourceList list) {
    // Not if the data source uses the name for something else
    if (graph.getPrefixMapping().getNsPrefixURI(Hydra.PREFIX) == null) {
      graph.getPrefixMapping().setNsPrefix(Hydra.PREFIX, Hydra.NAMESPACE);
    }
    Node collection = uri(list.uri());
    Node assertion = NodeFactory.createBlankNode();
    graph.add(collection, TYPE, uri(Hydra.COLLECTION_CLASS));
    graph.add(collection, uri(Hydra.MEMBER_ASSERTION), assertion);
    graph.add(assertion, uri(Hydra.SUBJECT), resource);
    graph.add(assertion, uri(Hydra.PROPERTY), uri(list.property()));
    return collection;
  }

  private static Description finish(Description description, Node document) {
    Graph graph = description.graph();
    if (!description.complete()) {
      graph.add(document, TYPE, INCOMPLETE);
    }
    return new Description(
        new ReadOnlyGraph(graph), description.complete(), description.continued());
  }

  private static Node uri(String uri) {
    return NodeFactory.createURI(uri);
  }
}
