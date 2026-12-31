package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The queries with which an endpoint describes a resource, per profile. They are templates in which
 * {@code ?resource} stands for the resource, and they define what the description holds (ADR 0032).
 *
 * @param byProfile the queries by the name of the profile
 * @param shipped whether these are {@link #SHIPPED}. Only then does SPieGeL decide what they hold
 * @param fragments who fetches the resources whose URI is a fragment of the document, if the
 *     description holds them
 * @param maxTriples the ceiling: the highest number of triples that they may return together
 * @param largeProperties the properties of which a description holds only the first values
 */
public record DescriptionQueries(
    Map<String, List<String>> byProfile,
    boolean shipped,
    Fragments fragments,
    int maxTriples,
    List<LargeProperty> largeProperties) {

  /** The profile of an endpoint that configures none. */
  public static final String DEFAULT_PROFILE = "default";

  /** The queries that SPieGeL ships for {@link #DEFAULT_PROFILE}. */
  public static final List<String> SHIPPED = List.of(read("default-description.rq"));

  /**
   * The query that SPieGeL ships for the terms of a vocabulary. In this one, {@code ?document}
   * stands for the URL of the document.
   */
  public static final String SHIPPED_FOR_TERMS = read("default-terms.rq");

  /** What a description holds of the fragments of its document (ADR 0031, decision 4). */
  public enum Fragments {
    /** Nothing: it is about the resource. */
    NONE,
    /** What the queries of the endpoint return, in which {@code ?document} is filled in. */
    OWN_QUERIES,
    /**
     * What {@link #SHIPPED_FOR_TERMS} returns. The other queries then run for the document too,
     * next to the resource, and have {@code ?document} filled in as well.
     */
    DEFAULT_QUERY
  }

  public DescriptionQueries {
    byProfile =
        byProfile.entrySet().stream()
            .collect(
                Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> List.copyOf(e.getValue())));
    largeProperties = List.copyOf(largeProperties);
  }

  private static String read(String file) {
    try (InputStream in = DescriptionQueries.class.getResourceAsStream(file)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
