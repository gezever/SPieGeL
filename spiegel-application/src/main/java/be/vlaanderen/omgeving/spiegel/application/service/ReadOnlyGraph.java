package be.vlaanderen.omgeving.spiegel.application.service;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.WrappedGraph;
import org.apache.jena.shared.AddDeniedException;
import org.apache.jena.shared.DeleteDeniedException;

/**
 * A graph that nobody can change or close, so that several requests can read it at the same time
 * (ADR 0020, decision 2). Jena's own read-only graph belongs to its SPARQL engine, which the core
 * does not use.
 */
final class ReadOnlyGraph extends WrappedGraph {

  /**
   * @param graph the graph, which must not be changed any more
   */
  ReadOnlyGraph(Graph graph) {
    super(graph);
    graph.getPrefixMapping().lock();
  }

  @Override
  public void add(Triple triple) {
    throw new AddDeniedException("This graph is read-only");
  }

  @Override
  public void performAdd(Triple triple) {
    throw new AddDeniedException("This graph is read-only");
  }

  @Override
  public void delete(Triple triple) {
    throw new DeleteDeniedException("This graph is read-only");
  }

  @Override
  public void performDelete(Triple triple) {
    throw new DeleteDeniedException("This graph is read-only");
  }

  @Override
  public void remove(Node subject, Node predicate, Node object) {
    throw new DeleteDeniedException("This graph is read-only");
  }

  @Override
  public void clear() {
    throw new DeleteDeniedException("This graph is read-only");
  }

  @Override
  public void close() {
    // Others may still be reading it
  }
}
