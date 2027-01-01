package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.FoundLabels;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetAccessLevelUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheEntry;
import be.vlaanderen.omgeving.spiegel.application.port.out.CacheKey;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.LabelRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedSet;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * Application service that implements {@link GetLabelsUseCase}.
 *
 * <p>It asks the data source once for all terms that it does not know yet, and stores the answer
 * for each of them and for the level of the caller, also that there is no label. Most pages of a
 * tenant have the same properties, so after a few of them there is nothing left to ask.
 */
@Slf4j
public class GetLabelsService implements GetLabelsUseCase {

  private final LabelRepository labels;
  private final CachePort cache;
  private final VersionPort versions;
  private final GetAccessLevelUseCase levels;

  public GetLabelsService(
      LabelRepository labels, CachePort cache, VersionPort versions, GetAccessLevelUseCase levels) {
    this.labels = Objects.requireNonNull(labels, "labels");
    this.cache = new ForgivingCache(cache);
    this.versions = Objects.requireNonNull(versions, "versions");
    this.levels = Objects.requireNonNull(levels, "levels");
  }

  @Override
  public FoundLabels getLabels(
      UserContext userContext, String endpoint, SequencedSet<String> terms) {
    AccessLevel level = levels.getAccessLevel(userContext, endpoint);
    Version version = versions.current(endpoint);
    Graph found = GraphMemFactory.createDefaultGraphSameTerm();
    List<String> unknown = new ArrayList<>();
    // Counted before looking in the cache, so that the same page always gets the same labels
    for (String term : terms.stream().limit(MAX_TERMS).toList()) {
      Optional<CacheEntry> stored =
          cache.find(CacheKey.ofLabels(endpoint, term, level, version.value()));
      if (stored.isPresent()) {
        stored.get().description().ifPresent(known -> addAll(found, known.graph()));
      } else {
        unknown.add(term);
      }
    }
    if (unknown.isEmpty()) {
      return new FoundLabels(found, true);
    }
    Graph answer;
    try {
      answer = labels.findLabels(level, endpoint, unknown);
    } catch (SourceFailedException e) {
      log.warn("There are no labels of properties: {}", e.getMessage());
      return new FoundLabels(found, false);
    }
    for (String term : unknown) {
      Graph own = GraphMemFactory.createDefaultGraphSameTerm();
      answer.find(NodeFactory.createURI(term), Node.ANY, Node.ANY).forEachRemaining(own::add);
      addAll(found, own);
      store(CacheKey.ofLabels(endpoint, term, level, version.value()), version, own);
    }
    return new FoundLabels(found, true);
  }

  private void store(CacheKey key, Version version, Graph own) {
    Optional<Description> entry =
        own.isEmpty()
            ? Optional.empty()
            : Optional.of(new Description(new ReadOnlyGraph(own), true));
    cache.store(
        key,
        new CacheEntry(entry, version.value()),
        version.lifetime().orElse(ForgivingCache.NO_END));
  }

  private static void addAll(Graph target, Graph source) {
    source.find().forEachRemaining(target::add);
  }
}
