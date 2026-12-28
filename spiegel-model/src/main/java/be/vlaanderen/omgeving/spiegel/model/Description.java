package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;
import org.apache.jena.graph.Graph;

/**
 * The description of a resource, independent of the format in which it is published.
 *
 * @param graph the triples
 * @param complete whether the graph holds everything that the data source has for this description.
 *     It does not if there are more triples than the ceiling of the tenant (NFR-OPS-09)
 */
public record Description(Graph graph, boolean complete) {

  /** The class of a document that leaves out a part of the description (ADR 0033). */
  public static final String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteDescription";

  public Description {
    Objects.requireNonNull(graph, "graph");
  }
}
