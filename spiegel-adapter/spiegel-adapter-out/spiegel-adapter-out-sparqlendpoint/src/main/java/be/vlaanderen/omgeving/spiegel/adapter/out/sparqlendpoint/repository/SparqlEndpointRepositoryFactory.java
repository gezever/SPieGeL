package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.QueryCatalogue;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import java.net.Authenticator;
import java.net.PasswordAuthentication;
import java.net.http.HttpClient;

/** Creates a {@link ResourceRepository} per configured SPARQL endpoint (ADR 0029). */
public class SparqlEndpointRepositoryFactory {

  /**
   * Creates the repository of a data source.
   *
   * @param configuration the data source
   * @param queries the queries of all endpoints
   */
  public ResourceRepository create(
      SparqlEndpointConfiguration configuration, QueryCatalogue queries) {
    HttpClient.Builder client =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            // Only the configured data source is contacted, wherever it may redirect (NFR-SEC-06).
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(configuration.timeout());
    if (configuration.credentials() != null) {
      client.authenticator(authenticator(configuration.credentials()));
    }
    return new SparqlEndpointRepository(configuration, client.build(), queries);
  }

  private static Authenticator authenticator(Credentials credentials) {
    return new Authenticator() {
      @Override
      protected PasswordAuthentication getPasswordAuthentication() {
        return new PasswordAuthentication(
            credentials.username(), credentials.password().toCharArray());
      }
    };
  }
}
