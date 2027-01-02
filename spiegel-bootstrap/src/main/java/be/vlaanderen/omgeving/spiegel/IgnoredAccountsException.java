package be.vlaanderen.omgeving.spiegel;

import java.util.Set;

/** Data sources with several access levels do not look at the account that they are sent. */
final class IgnoredAccountsException extends RuntimeException {

  IgnoredAccountsException(Set<String> dataSources) {
    super(
        "These data sources answer to an account that does not exist. They ignore accounts, so"
            + " access levels with the same address would all get the same data: '"
            + String.join("', '", dataSources)
            + "'");
  }
}
