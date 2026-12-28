package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * The read-only account with which a data source is read (NFR-SEC-01).
 *
 * @param username the name of the account
 * @param password its password
 */
public record Credentials(String username, String password) {

  public Credentials {
    Objects.requireNonNull(username, "username");
    Objects.requireNonNull(password, "password");
  }

  /** The value of the {@code Authorization} header for HTTP Basic authentication. */
  public String basicAuthorisation() {
    byte[] account = (username + ":" + password).getBytes(StandardCharsets.UTF_8);
    return "Basic " + Base64.getEncoder().encodeToString(account);
  }

  /** Leaves the password out, so that it never ends up in a log. */
  @Override
  public String toString() {
    return "Credentials[username=" + username + "]";
  }
}
