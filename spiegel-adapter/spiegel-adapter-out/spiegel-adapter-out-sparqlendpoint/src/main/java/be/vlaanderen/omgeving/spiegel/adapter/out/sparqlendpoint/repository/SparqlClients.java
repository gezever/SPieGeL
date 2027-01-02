package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.util.EnumMap;
import java.util.Map;

/**
 * The clients of one data source, one for each access level that it has. They share nothing, so
 * that no connection is ever used for two accounts.
 */
final class SparqlClients {

  private final String dataSource;
  private final Map<AccessLevel, SparqlClient> byLevel = new EnumMap<>(AccessLevel.class);

  SparqlClients(SparqlEndpointConfiguration configuration) {
    dataSource = configuration.name();
    configuration
        .levels()
        .keySet()
        .forEach(level -> byLevel.put(level, new SparqlClient(configuration, level)));
  }

  /**
   * Returns the client for a level.
   *
   * @throws IllegalArgumentException if the data source does not have the level. Another level in
   *     its place would show too little, or too much
   */
  SparqlClient at(AccessLevel level) {
    SparqlClient client = byLevel.get(level);
    if (client == null) {
      throw new IllegalArgumentException(
          "Data source '%s' has no level '%s'".formatted(dataSource, level.id()));
    }
    return client;
  }
}
