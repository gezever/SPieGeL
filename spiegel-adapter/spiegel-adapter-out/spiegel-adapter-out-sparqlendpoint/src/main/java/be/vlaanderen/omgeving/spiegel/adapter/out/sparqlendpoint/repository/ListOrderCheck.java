package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.jena.graph.Triple;

/**
 * Checks that a data source can divide a list over pages (ADR 0015). For that, it has to keep the
 * order of a query within the query, and to order IRIs by code point or by the halves of UTF-16, as
 * {@link MemberSelection} expects. Otherwise members would be missing from a list without an error.
 *
 * <p>It asks for the pages of a few IRIs that are part of the query, so it needs no data. That
 * finds a data source that always divides them wrongly. It proves nothing about one that does so
 * only for some data, such as a long list.
 *
 * <p>Like {@link DataVersionReader}, it takes no place in the pool of the data source.
 */
public class ListOrderCheck {

  private static final String RESOURCE = "https://example.org/list";
  private static final String MEMBERS = "https://example.org/";
  private static final LargeProperty PROPERTY =
      new LargeProperty("ex", "https://example.org/ns/", "member", 3);

  /**
   * By code point, and so by UTF-16. An order that ignores case, accents or punctuation, or that
   * compares numbers by value, puts some of them on another page.
   */
  private static final List<String> ORDERED =
      List.of("10", "9", "B", "C", "a-c", "a/d", "ab", "b", "c", "e", "z", "\u00e9");

  /** The order in which they are sent, which is neither the right one nor its reverse. */
  private static final List<Integer> SENT = List.of(7, 2, 11, 4, 9, 0, 6, 3, 10, 1, 8, 5);

  private final SparqlClient client;

  /**
   * @param dataSource the data source
   * @param level the level whose address and account are used
   */
  public ListOrderCheck(SparqlEndpointConfiguration dataSource, AccessLevel level) {
    this.client = new SparqlClient(dataSource, level);
  }

  /**
   * Asks for every page.
   *
   * @return whether each has the members that belong on it
   * @throws SourceFailedException if the data source fails, does not answer in time, or answers
   *     with something else than members
   */
  public boolean dividesInOrder() {
    List<String> ordered = ORDERED.stream().map(MEMBERS::concat).toList();
    List<String> sent = SENT.stream().map(ordered::get).toList();
    for (int number = 1; number <= ordered.size() / PROPERTY.pageSize(); number++) {
      int start = (number - 1) * PROPERTY.pageSize();
      Set<String> expected = Set.copyOf(ordered.subList(start, start + PROPERTY.pageSize()));
      if (!page(number, sent).equals(expected)) {
        return false;
      }
    }
    return true;
  }

  private Set<String> page(int number, List<String> members) {
    String purpose = "the order of lists";
    // Room for all, in case the data source ignores the limit
    BoundedGraph answer = new BoundedGraph(members.size());
    String query =
        SparqlEndpointRepository.fillIn(ListQueries.sample(PROPERTY, number, members), RESOURCE);
    SparqlEndpointRepository.read(client, purpose, query, RESOURCE, answer);
    Set<String> found = new HashSet<>();
    for (Triple triple : answer.graph().find().toList()) {
      if (!triple.getObject().isURI() || !members.contains(triple.getObject().getURI())) {
        throw client.failed(purpose, "an answer with something else than was asked for");
      }
      found.add(triple.getObject().getURI());
    }
    if (found.isEmpty() && number == 1) {
      throw client.failed(purpose, "an empty answer");
    }
    return found;
  }
}
