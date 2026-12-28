package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

/**
 * A property whose values that are IRIs are paged (ADR 0015). Its IRI becomes part of queries, so
 * the configuration has been checked for characters that an IRI cannot have.
 *
 * @param prefix the prefix of its name
 * @param namespace what the prefix stands for
 * @param localName the rest of its name
 * @param pageSize the number of members on a page, which is less than the ceiling
 */
public record LargeProperty(String prefix, String namespace, String localName, int pageSize) {

  /** The prefixed name. */
  public String name() {
    return prefix + ":" + localName;
  }

  public String iri() {
    return namespace + localName;
  }
}
