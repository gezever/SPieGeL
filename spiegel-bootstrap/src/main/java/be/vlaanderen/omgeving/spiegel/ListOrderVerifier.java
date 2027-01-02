package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.ListOrderCheck;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.net.URI;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;

/**
 * Stops SPieGeL from starting when a data source with large properties cannot divide a list over
 * pages (ADR 0015). Members would otherwise be missing from its lists without an error.
 */
@Slf4j
final class ListOrderVerifier {

  private final List<SparqlEndpointConfiguration> dataSources;

  ListOrderVerifier(List<SparqlEndpointConfiguration> dataSources) {
    this.dataSources =
        dataSources.stream()
            .filter(
                dataSource ->
                    dataSource.queries().values().stream()
                        .anyMatch(queries -> !queries.largeProperties().isEmpty()))
            .toList();
  }

  /**
   * Checks all data sources at the same time, at each address that they have. One that cannot be
   * checked gives a warning only: as for the data version (ADR 0033), a store that is down does not
   * stop SPieGeL from starting.
   *
   * @throws UnorderedListsException if any data source divides a list wrongly
   */
  void verify() {
    Set<String> unordered = new ConcurrentSkipListSet<>();
    try (ExecutorService checks = Executors.newVirtualThreadPerTaskExecutor()) {
      for (SparqlEndpointConfiguration dataSource : dataSources) {
        for (AccessLevel level : levelsToCheck(dataSource)) {
          checks.execute(
              () -> {
                if (!dividesInOrder(dataSource, level)) {
                  unordered.add(dataSource.name());
                }
              });
        }
      }
    }
    if (!unordered.isEmpty()) {
      throw new UnorderedListsException(unordered);
    }
  }

  /** The lowest level of each address. An account does not change how a store orders. */
  private static Collection<AccessLevel> levelsToCheck(SparqlEndpointConfiguration dataSource) {
    Map<URI, AccessLevel> byAddress = new HashMap<>();
    new TreeMap<>(dataSource.levels())
        .forEach((level, access) -> byAddress.putIfAbsent(access.url(), level));
    return byAddress.values();
  }

  private static boolean dividesInOrder(SparqlEndpointConfiguration dataSource, AccessLevel level) {
    try {
      return new ListOrderCheck(dataSource, level).dividesInOrder();
    } catch (SourceFailedException e) {
      log.atWarn()
          .addKeyValue("spiegel.data_source", dataSource.name())
          .log(
              "It could not be checked whether data source '{}' keeps the order of lists. If it does"
                  + " not, members are missing from them. {}",
              dataSource.name(),
              e.getMessage());
      return true;
    }
  }
}
