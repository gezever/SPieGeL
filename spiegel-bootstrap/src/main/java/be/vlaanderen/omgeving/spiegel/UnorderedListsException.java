package be.vlaanderen.omgeving.spiegel;

import java.util.Set;

/** Data sources with large properties cannot divide a list over pages. */
final class UnorderedListsException extends RuntimeException {

  UnorderedListsException(Set<String> dataSources) {
    super(
        "These data sources do not keep the order of lists, so members would be missing from the"
            + " pages of large properties: '"
            + String.join("', '", dataSources)
            + "'");
  }
}
