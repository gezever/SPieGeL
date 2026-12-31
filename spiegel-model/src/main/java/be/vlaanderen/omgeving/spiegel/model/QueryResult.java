package be.vlaanderen.omgeving.spiegel.model;

import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

/** The result of a SPARQL query, independent of the format in which it is published. */
public sealed interface QueryResult {

  /** The class of a document that leaves out a part of the result (ADR 0011). */
  String INCOMPLETE = "https://w3id.org/spiegel/ns#IncompleteResult";

  /** Whether this is all that the data source has. */
  boolean complete();

  /** The number of rows or triples, or 1 for a truth value. */
  int size();

  /**
   * The result of a {@code SELECT}.
   *
   * @param variables the names of the columns, without a question mark
   * @param rows the rows in their order. Each has a value per variable, or {@code null} where it
   *     has none
   */
  record Rows(List<String> variables, List<List<Node>> rows, boolean complete)
      implements QueryResult {

    @Override
    public int size() {
      return rows.size();
    }
  }

  /** The result of an {@code ASK}. */
  record Truth(boolean value) implements QueryResult {

    @Override
    public boolean complete() {
      return true;
    }

    @Override
    public int size() {
      return 1;
    }
  }

  /**
   * The result of a {@code CONSTRUCT} or {@code DESCRIBE}.
   *
   * @param graph the triples, with the prefixes of the query
   */
  record Triples(Graph graph, boolean complete) implements QueryResult {

    @Override
    public int size() {
      return graph.size();
    }
  }
}
