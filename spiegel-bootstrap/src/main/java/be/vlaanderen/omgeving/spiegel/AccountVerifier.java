package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.AccountCheck;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/**
 * Stops SPieGeL from starting when access levels share the address of a data source that ignores
 * accounts (ADR 0011, decision 7). Callers of every level would otherwise get the same data.
 */
@Slf4j
final class AccountVerifier {

  private final List<SparqlEndpointConfiguration> dataSources;

  AccountVerifier(List<SparqlEndpointConfiguration> dataSources) {
    this.dataSources = dataSources;
  }

  /**
   * Checks every address that is sent an account, all at the same time. One that cannot be checked
   * gives a warning only: a store that is down does not stop SPieGeL from starting.
   *
   * @throws IgnoredAccountsException if any data source ignores accounts while levels depend on it
   */
  void verify() {
    Set<String> ignoring = new ConcurrentSkipListSet<>();
    try (ExecutorService checks = Executors.newVirtualThreadPerTaskExecutor()) {
      for (SparqlEndpointConfiguration dataSource : dataSources) {
        byAddress(dataSource)
            .forEach(
                (url, levels) -> {
                  if (levels.stream().anyMatch(access -> access.credentials() != null)) {
                    checks.execute(
                        () -> {
                          if (!usesAccounts(dataSource, url, levels.size() > 1)) {
                            ignoring.add(dataSource.name());
                          }
                        });
                  }
                });
      }
    }
    if (!ignoring.isEmpty()) {
      throw new IgnoredAccountsException(ignoring);
    }
  }

  private static Map<URI, List<SourceAccess>> byAddress(SparqlEndpointConfiguration dataSource) {
    Collection<SourceAccess> levels = dataSource.levels().values();
    return levels.stream().collect(Collectors.groupingBy(SourceAccess::url));
  }

  /** Returns {@code false} only if it is certain that accounts are ignored, and that it matters. */
  private static boolean usesAccounts(
      SparqlEndpointConfiguration dataSource, URI url, boolean required) {
    try {
      if (new AccountCheck(dataSource, url).refusesUnknownAccount()) {
        return true;
      }
      if (!required) {
        log.atWarn()
            .addKeyValue("spiegel.data_source", dataSource.name())
            .log(
                "Data source '{}' answers to an account that does not exist. It probably ignores the"
                    + " account that is configured, and only gives what is public there",
                dataSource.name());
      }
      return !required;
    } catch (SourceFailedException e) {
      log.atWarn()
          .addKeyValue("spiegel.data_source", dataSource.name())
          .log(
              "It could not be checked whether data source '{}' looks at the account that it is"
                  + " sent. If it does not, {}. {}",
              dataSource.name(),
              required
                  ? "all access levels with the same address get the same data"
                  : "it only gives what is public there",
              e.getMessage());
      return true;
    }
  }
}
