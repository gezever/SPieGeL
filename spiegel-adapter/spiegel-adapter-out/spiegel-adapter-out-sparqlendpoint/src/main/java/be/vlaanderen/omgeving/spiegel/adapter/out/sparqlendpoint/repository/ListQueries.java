package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;

/**
 * Makes the queries for the values of large properties (ADR 0015). In all of them, {@code
 * ?resource} stands for the resource, as in the queries of the configuration.
 *
 * <p>To know whether there is a next page, they can ask for one member more than a page has. {@link
 * MemberSelection} takes it out again.
 */
final class ListQueries {

  /** The same as for a linked resource in the default description. */
  private static final String LABELS =
      """
        OPTIONAL {
          ?member ?presentation ?text .
          FILTER (?presentation IN (rdfs:label, skos:prefLabel, dct:title, rdf:type))
        }
      """;

  private static final String PREFIXES =
      """
      PREFIX dct: <http://purl.org/dc/terms/>
      PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
      """;

  private ListQueries() {}

  /** The members of a page and the one after them, with their labels and types. */
  static String page(LargeProperty property, int number) {
    return page(property, number, property.pageSize() + 1, "?member ?presentation ?text .", LABELS);
  }

  /**
   * Members alone.
   *
   * @param limit how many: those of the page, or one more
   */
  static String members(LargeProperty property, int number, int limit) {
    return page(property, number, limit, "", "");
  }

  /**
   * The members are sorted in a query within the query, because Virtuoso refuses to sort more than
   * 10,000 rows for a limit with an offset.
   */
  private static String page(
      LargeProperty property, int number, int limit, String template, String labels) {
    long offset = (number - 1L) * property.pageSize();
    return prefixes(property)
        + """
        CONSTRUCT { ?resource <%1$s> ?member . %2$s }
        WHERE {
          {
            SELECT ?member
            WHERE {
              {
                SELECT DISTINCT ?member
                WHERE { ?resource <%1$s> ?member . FILTER isIRI(?member) }
                ORDER BY STR(?member)
              }
            }
            LIMIT %3$d OFFSET %4$d
          }
        %5$s}
        """
            .formatted(property.iri(), template, limit, offset, labels);
  }

  private static String prefixes(LargeProperty property) {
    String line = "PREFIX %s: <%s>\n".formatted(property.prefix(), property.namespace());
    // The labels need the usual meaning of these names, whatever the tenant calls so
    boolean isTaken = PREFIXES.contains("PREFIX " + property.prefix() + ": ");
    return isTaken ? PREFIXES : PREFIXES + line;
  }
}
