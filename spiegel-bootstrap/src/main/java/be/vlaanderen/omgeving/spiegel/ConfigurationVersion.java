package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Derives the version of a tenant's configuration from everything in it that determines a
 * description (ADR 0020). Equal configurations have equal versions, on every node and after every
 * start.
 *
 * <p>Every part is added in a fixed order, because the order of Java's immutable maps differs from
 * start to start. Each text is preceded by its length, so that what moves from one part to the next
 * also gives another version.
 */
final class ConfigurationVersion {

  private static final int LENGTH = 16;

  private final MessageDigest digest;

  private ConfigurationVersion() {
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e); // every Java platform has it
    }
  }

  /**
   * Returns the version of a tenant.
   *
   * @param tenant the tenant
   * @param dataVersion how its data version is read, or {@code null} if it has none
   * @param dataSources all data sources
   */
  static String of(
      TenantConfiguration tenant,
      TenantSettings.DataVersion dataVersion,
      List<SparqlEndpointConfiguration> dataSources) {
    ConfigurationVersion version = new ConfigurationVersion();
    version.add(tenant.base());
    version.add(dataVersion == null ? "" : dataVersion.query());
    version.add(dataVersion == null ? "" : dataVersion.dataSource().url());
    tenant.endpoints().stream()
        .sorted(Comparator.comparing(EndpointConfiguration::key))
        .forEach(endpoint -> version.add(endpoint, dataSources));
    JsonLdContexts contexts = tenant.contexts();
    if (contexts != null) {
      // Only the one in use. The others change no description
      version.add(contexts.inUse());
      version.add(contexts.files().get(contexts.inUse()));
    }
    return HexFormat.of().formatHex(version.digest.digest()).substring(0, LENGTH);
  }

  private void add(EndpointConfiguration endpoint, List<SparqlEndpointConfiguration> dataSources) {
    add(endpoint.key());
    add(endpoint.path());
    switch (endpoint) {
      case EndpointConfiguration.Redirect redirect -> add(redirect.location().text());
      case EndpointConfiguration.Document document -> {
        add(document.resource().text());
        add(document.defaultProfile());
        for (SparqlEndpointConfiguration dataSource : dataSources) {
          DescriptionQueries queries = dataSource.queries().get(endpoint.key());
          if (queries != null) {
            add(dataSource.url());
            add(queries);
          }
        }
      }
    }
  }

  private void add(DescriptionQueries queries) {
    add(queries.maxTriples());
    queries.byProfile().entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .forEach(
            profile -> {
              add(profile.getKey());
              add(profile.getValue().size());
              profile.getValue().forEach(this::add);
            });
    // Nothing for none, so that the version of a tenant without them stays as it was
    if (!queries.largeProperties().isEmpty()) {
      // The same text leaves the members out as SPieGeL's own query, and not as one of the tenant
      add(queries.shipped());
    }
    for (LargeProperty property : queries.largeProperties()) {
      add(property.name());
      add(property.iri());
      add(property.pageSize());
    }
  }

  private void add(Object part) {
    byte[] text = part.toString().getBytes(StandardCharsets.UTF_8);
    digest.update((text.length + ":").getBytes(StandardCharsets.UTF_8));
    digest.update(text);
  }
}
