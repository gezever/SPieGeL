package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import java.util.List;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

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
          FILTER (?presentation IN (rdfs:label, skos:prefLabel, dct:title, rdf:type) && !isBlank(?text))
        }
      """;

  private static final String PREFIXES =
      """
      PREFIX dct: <http://purl.org/dc/terms/>
      PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
      """;

  /** The part of the shipped query that gives the values of the resource itself. */
  private static final String OWN_VALUES =
      """
          ?resource ?property ?value .
          BIND (?resource AS ?subject)
      """;

  private ListQueries() {}

  /**
   * The shipped query for a description, without the members of the lists. Other values of the same
   * properties stay, and so do the properties of nested blank nodes.
   */
  static String withoutMembers(String shipped, List<LargeProperty> properties) {
    if (!shipped.contains(OWN_VALUES)) {
      throw new IllegalArgumentException("Not the shipped query");
    }
    String iris =
        properties.stream()
            .map(property -> "<" + property.iri() + ">")
            .collect(Collectors.joining(", "));
    String filter = "    FILTER (!isIRI(?value) || ?property NOT IN (" + iris + "))\n";
    // An IRI can have a $, which means something else in a replacement
    return shipped.replace(
        OWN_VALUES,
        OWN_VALUES.replaceFirst("(?m)^ *BIND", Matcher.quoteReplacement(filter) + "$0"));
  }

  /**
   * The first members of each list and the one after them, with their labels and types. Without an
   * offset, Virtuoso can sort them directly, and Fuseki is faster that way.
   */
  static String firstMembers(List<LargeProperty> properties) {
    String lists =
        properties.stream()
            .map(
                property ->
                    """
                      {
                        {
                          SELECT DISTINCT ?member
                          WHERE { ?resource <%1$s> ?member . FILTER isIRI(?member) }
                          ORDER BY STR(?member)
                          LIMIT %2$d
                        }
                        BIND (<%1$s> AS ?property)
                      }
                    """
                        .formatted(property.iri(), property.pageSize() + 1))
            .collect(Collectors.joining("  UNION\n"));
    return prefixes(properties)
        + "CONSTRUCT { ?resource ?property ?member . ?member ?presentation ?text . }\nWHERE {\n"
        + lists
        + LABELS
        + "}\n";
  }

  /** The members of a page and the one after them, with their labels and types. */
  static String page(LargeProperty property, int number) {
    return page(
        property,
        number,
        property.pageSize() + 1,
        "?member ?presentation ?text .",
        values(property),
        LABELS);
  }

  /**
   * Members alone.
   *
   * @param limit how many: those of the page, or one more
   */
  static String members(LargeProperty property, int number, int limit) {
    return page(property, number, limit, "", values(property), "");
  }

  /**
   * A page of the given members instead of those in the data, to see in which order a data source
   * divides them. The rest of the query is the same as for a page of a list.
   */
  static String sample(LargeProperty property, int number, List<String> members) {
    String values =
        members.stream()
            .map(member -> "<" + member + ">")
            .collect(Collectors.joining(" ", "VALUES ?member { ", " }"));
    return page(property, number, property.pageSize(), "", values, "");
  }

  private static String values(LargeProperty property) {
    return "?resource <" + property.iri() + "> ?member .";
  }

  /**
   * The members are sorted in a query within the query, because Virtuoso refuses to sort more than
   * 10,000 rows for a limit with an offset. SPARQL does not promise that the order survives that,
   * so {@link ListOrderCheck} tries it when SPieGeL starts.
   */
  private static String page(
      LargeProperty property,
      int number,
      int limit,
      String template,
      String members,
      String labels) {
    long offset = (number - 1L) * property.pageSize();
    return prefixes(List.of(property))
        + """
        CONSTRUCT { ?resource <%1$s> ?member . %2$s }
        WHERE {
          {
            SELECT ?member
            WHERE {
              {
                SELECT DISTINCT ?member
                WHERE { %6$s FILTER isIRI(?member) }
                ORDER BY STR(?member)
              }
            }
            LIMIT %3$d OFFSET %4$d
          }
        %5$s}
        """
            .formatted(property.iri(), template, limit, offset, labels, members);
  }

  /** With the names of the properties too, because a store can give them to the client. */
  private static String prefixes(List<LargeProperty> properties) {
    return properties.stream()
        // The labels need the usual meaning of these names, whatever the tenant calls so
        .filter(property -> !PREFIXES.contains("PREFIX " + property.prefix() + ": "))
        .map(property -> "PREFIX %s: <%s>\n".formatted(property.prefix(), property.namespace()))
        .distinct()
        .collect(Collectors.joining("", PREFIXES, ""));
  }
}
