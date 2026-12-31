package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.model.Description;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.riot.system.StreamRDFWrapper;

/**
 * Collects the triples of a description while they are being read, up to a ceiling (NFR-OPS-09). A
 * triple that comes twice counts once.
 *
 * <p>Several answers can be read into it at the same time. Once it has overflown it never changes
 * again, so that the description can be used while the other readers are still being stopped.
 */
final class BoundedGraph extends StreamRDFWrapper {

  private final Graph graph;
  private final int ceiling;
  private int size;
  private boolean overflown;

  BoundedGraph(int ceiling) {
    this(GraphMemFactory.createDefaultGraphSameTerm(), ceiling);
  }

  private BoundedGraph(Graph graph, int ceiling) {
    super(StreamRDFLib.graph(graph));
    this.graph = graph;
    this.ceiling = ceiling;
  }

  /**
   * Adds a triple.
   *
   * @throws CeilingReachedException if there is no room for it. This is what stops the parser
   */
  @Override
  public synchronized void triple(Triple triple) {
    if (!overflown && graph.contains(triple)) {
      return;
    }
    if (overflown || size == ceiling) {
      overflown = true;
      throw new CeilingReachedException();
    }
    super.triple(triple);
    size++;
  }

  @Override
  public synchronized void prefix(String prefix, String uri) {
    if (!overflown) {
      super.prefix(prefix, uri);
    }
  }

  /**
   * Adds triples, as far as there is room.
   *
   * @return whether there was room for all
   */
  synchronized boolean addAll(Iterable<Triple> triples) {
    try {
      triples.forEach(this::triple);
      return true;
    } catch (CeilingReachedException e) {
      return false;
    }
  }

  /** Adds what has been read into another graph, as far as there is room, with its prefixes. */
  synchronized void addAll(BoundedGraph other) {
    other.graph().getPrefixMapping().getNsPrefixMap().forEach(this::prefix);
    if (addAll(other.graph().find().toList()) && other.isOverflown()) {
      markOverflown();
    }
  }

  /** What has been read. Nobody may read into it any more. */
  synchronized Graph graph() {
    return graph;
  }

  /** Whether there were more triples than the ceiling allows. */
  synchronized boolean isOverflown() {
    return overflown;
  }

  /** Says that something is missing, although there was room for it here. */
  synchronized void markOverflown() {
    overflown = true;
  }

  /**
   * @param continued the IRIs of the properties of which there can be more values
   */
  synchronized Description toDescription(Set<String> continued) {
    return new Description(graph, !overflown, continued);
  }

  private static final class CeilingReachedException extends RuntimeException {

    private CeilingReachedException() {
      super("The ceiling is reached", null, false, false);
    }
  }
}
