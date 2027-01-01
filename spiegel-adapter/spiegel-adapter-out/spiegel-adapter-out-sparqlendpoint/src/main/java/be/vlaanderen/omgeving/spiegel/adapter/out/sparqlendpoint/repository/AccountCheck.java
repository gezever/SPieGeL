package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.net.URI;
import java.util.UUID;

/**
 * Checks whether a data source looks at the account that it is sent (ADR 0011, decision 7), by
 * asking something with one that does not exist. A store that answers that gives every access level
 * the same data, and nothing in its answers would tell.
 *
 * <p>It proves nothing about what the real accounts may read. Like {@link DataVersionReader}, it
 * takes no place in the pool of the data source.
 */
public class AccountCheck {

  private static final String PURPOSE = "the check of accounts";

  private final SparqlClient client;

  /**
   * @param dataSource the data source
   * @param url the address to check, which is that of one of its levels
   */
  public AccountCheck(SparqlEndpointConfiguration dataSource, URI url) {
    // Made up anew each time, so that nobody can have added it to a store
    Credentials madeUp =
        new Credentials("spiegel-check-" + UUID.randomUUID(), UUID.randomUUID().toString());
    this.client =
        new SparqlClient(
            "'" + dataSource.name() + "'", new SourceAccess(url, madeUp), dataSource.timeout());
  }

  /**
   * Asks a question that needs no data.
   *
   * @return {@code true} if the data source refuses the account, and {@code false} if it answers
   * @throws SourceFailedException if it fails in another way, so that nothing is known
   */
  public boolean refusesUnknownAccount() {
    int status =
        client.status(
            PURPOSE,
            "ASK {}",
            "application/sparql-results+json, application/sparql-results+xml;q=0.8");
    return switch (status) {
      case 200 -> false;
      case 401, 403 -> true;
      default -> throw client.failed(PURPOSE, "HTTP status " + status);
    };
  }
}
