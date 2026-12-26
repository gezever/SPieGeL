package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.model.Description;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.riot.system.StreamRDFWrapper;

/**
 * Collects the triples of a description while they are being read, up to a ceiling (NFR-OPS-09). A
 * triple that comes twice counts once.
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
  public void triple(Triple triple) {
    if (graph.contains(triple)) {
      return;
    }
    if (size == ceiling) {
      overflown = true;
      throw new CeilingReachedException();
    }
    super.triple(triple);
    size++;
  }

  /** Whether there were more triples than the ceiling allows. */
  boolean isOverflown() {
    return overflown;
  }

  Description toDescription() {
    return new Description(graph, !overflown);
  }

  private static final class CeilingReachedException extends RuntimeException {

    private CeilingReachedException() {
      super("The ceiling is reached", null, false, false);
    }
  }
}
