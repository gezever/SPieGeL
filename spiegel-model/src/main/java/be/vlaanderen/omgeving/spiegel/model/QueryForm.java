package be.vlaanderen.omgeving.spiegel.model;

/** The four forms of a SPARQL query. The form decides what kind of result a query has. */
public enum QueryForm {
  SELECT,
  ASK,
  CONSTRUCT,
  DESCRIBE;

  /** Whether the result is a graph, and not a table or a truth value. */
  public boolean hasGraph() {
    return this == CONSTRUCT || this == DESCRIBE;
  }
}
