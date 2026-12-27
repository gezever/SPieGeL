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
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * Application service that implements {@link GetResourceUseCase}.
 *
 * <p>The description is what the {@link ResourceRepository} returns, whatever that holds (ADR
 * 0032). This service only adds the links between the resource and its document (FR-URI-07), and
 * the mark of an incomplete description (ADR 0033).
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
    if (!UserContext.ANONYMOUS.equals(userContext)) {
      return Optional.empty();
    }
    Version version = versions.current(resource.endpoint());
    Optional<Outcome> stored = find(key(resource, profile, version));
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
    Outcome outcome = outcome(userContext, resource, profile);
    return outcome
        .entry()
        .description()
        .map(
            description ->
                new DescribedResource(description, outcome.entry().version(), outcome.fromCache()))
        .orElseThrow(() -> new ResourceNotFoundException(resource, outcome.fromCache()));
  }

  private Outcome outcome(UserContext userContext, SpResource resource, Profile profile) {
    Version version = versions.current(resource.endpoint());
    Supplier<CacheEntry> source = () -> fetch(userContext, resource, profile, version);
    if (!UserContext.ANONYMOUS.equals(userContext)) {
      // What this caller may see is not known here (open question 44), so it is not shared.
      return new Outcome(source.get(), false);
    }
    CacheKey key = key(resource, profile, version);
    return find(key).orElseGet(() -> fetchOnce(key, version.lifetime().orElse(NO_END), source));
  }

  private static CacheKey key(SpResource resource, Profile profile, Version version) {
    return new CacheKey(
        resource.endpoint(),
        resource.uri(),
        resource.documentUri(),
        profile.name(),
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

  private CacheEntry fetch(
      UserContext userContext, SpResource resource, Profile profile, Version version) {
    // Without a version of the data, only the moment tells one description from the next.
    String own =
        version.lifetime().isPresent() ? version.value() + " " + Instant.now() : version.value();
    return new CacheEntry(
        resourceRepository
            .findByResource(userContext, resource, profile)
            .filter(found -> !found.graph().isEmpty())
            .map(found -> complete(found, resource)),
        own);
  }

  /** Adds what the core knows of a description. After that, nobody can change it. */
  private static Description complete(Description description, SpResource resource) {
    Graph graph = description.graph();
    Node document = NodeFactory.createURI(resource.documentUri());
    if (!resource.uri().equals(resource.documentUri())) {
      Node thing = NodeFactory.createURI(resource.uri());
      graph.add(document, PRIMARY_TOPIC, thing);
      graph.add(thing, PAGE, document);
    }
    if (!description.complete()) {
      graph.add(document, TYPE, INCOMPLETE);
    }
    return new Description(new ReadOnlyGraph(graph), description.complete());
  }
}
