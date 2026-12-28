package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;
import java.util.Set;
import org.apache.jena.graph.Graph;

/**
 * The description of a resource, or a page of one of its lists, independent of the format in which
 * it is published.
 *
 * @param graph the triples
 * @param complete whether the graph holds everything that the data source has for this description.
 *     It does not if there are more triples than the ceiling of the tenant (NFR-OPS-09)
 * @param continued the IRIs of the large properties of which there can be more values than the
 *     graph holds. Unlike an incomplete description, this says where the others are: in the list
 */
public record Description(Graph graph, boolean complete, Set<String> continued) {

  /** The class of a document that leaves out a part of the description (ADR 0033). */
  public static final String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteDescription";

  public Description {
    Objects.requireNonNull(graph, "graph");
    continued = Set.copyOf(continued);
  }

  /** A description that holds all values of every property, unless it is incomplete. */
  public Description(Graph graph, boolean complete) {
    this(graph, complete, Set.of());
  }
}
