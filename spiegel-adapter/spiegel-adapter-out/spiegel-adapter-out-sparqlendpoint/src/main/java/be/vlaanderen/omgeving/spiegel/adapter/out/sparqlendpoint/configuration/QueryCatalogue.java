package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import be.vlaanderen.omgeving.spiegel.model.Profile;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The query templates that describe resources, per endpoint and profile.
 *
 * <p>The templates are trusted configuration. They are not checked, neither here nor when they run
 * (ADR 0011).
 */
public final class QueryCatalogue {

  private static final String DEFAULT_QUERY = "default-description.rq";

  private final Map<String, Map<String, List<String>>> queries;

  /**
   * Creates a catalogue.
   *
   * @param queries the query templates by the name of the profile, by the key of the endpoint
   */
  public QueryCatalogue(Map<String, Map<String, List<String>>> queries) {
    this.queries =
        queries.entrySet().stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
  }

  /** Returns the query templates of a profile of an endpoint. */
  public List<String> queries(String endpoint, Profile profile) {
    List<String> found = queries.getOrDefault(endpoint, Map.of()).get(profile.name());
    if (found == null) {
      throw new IllegalStateException(
          "No queries are configured for the endpoint " + endpoint + ", profile " + profile.name());
    }
    return found;
  }

  /** Returns the queries that SPieGeL ships for the profile {@code default} (ADR 0032). */
  public static List<String> defaultQueries() {
    try (InputStream input = QueryCatalogue.class.getResourceAsStream(DEFAULT_QUERY)) {
      return List.of(new String(input.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
