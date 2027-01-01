package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The rules about access as they are configured.
 *
 * @param byEndpoint the rules by the key of the endpoint, for those that read from a data source.
 *     All others are the same for everybody
 */
record ConfiguredAccess(Map<String, AccessRules> byEndpoint) implements AccessPort {

  ConfiguredAccess {
    byEndpoint = Map.copyOf(byEndpoint);
  }

  static ConfiguredAccess of(ConfigurationMapper.Result configuration) {
    Map<String, AccessRules> byEndpoint = new HashMap<>();
    for (SparqlEndpointConfiguration dataSource : configuration.dataSources()) {
      AccessRules rules = new AccessRules(Map.of(), dataSource.levels().keySet());
      Stream.of(dataSource.queries(), dataSource.callerQueries())
          .flatMap(queries -> queries.keySet().stream())
          .forEach(endpoint -> byEndpoint.put(endpoint, rules));
    }
    return new ConfiguredAccess(byEndpoint);
  }

  @Override
  public AccessRules rules(String endpoint) {
    return byEndpoint.getOrDefault(endpoint, AccessRules.PUBLIC_ONLY);
  }
}
