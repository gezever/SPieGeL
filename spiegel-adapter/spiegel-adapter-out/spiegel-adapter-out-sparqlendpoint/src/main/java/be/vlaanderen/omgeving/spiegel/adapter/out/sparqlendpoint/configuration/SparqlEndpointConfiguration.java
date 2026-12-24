package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * A data source that speaks the SPARQL 1.1 Protocol.
 *
 * @param name the name of the data source
 * @param url the URL to which queries are sent
 * @param timeout how long the data source may take to answer one query completely
 * @param credentials the account, or {@code null} if the data source asks for none
 */
public record SparqlEndpointConfiguration(
    String name, URI url, Duration timeout, Credentials credentials) {

  public SparqlEndpointConfiguration {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(url, "url");
    Objects.requireNonNull(timeout, "timeout");
  }
}
