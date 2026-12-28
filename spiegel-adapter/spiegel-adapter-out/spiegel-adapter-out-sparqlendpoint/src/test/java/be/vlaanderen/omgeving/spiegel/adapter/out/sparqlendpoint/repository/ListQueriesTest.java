package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import java.util.ArrayList;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The queries for lists, run by Jena, together with the choice of the members in the answer. */
class ListQueriesTest {

  private static final String RESOURCE = "https://data.example.org/id/list";
  private static final LargeProperty MEMBER =
      new LargeProperty("ex", "https://example.org/ns/", "member", 10);

  private final Model data = ModelFactory.createDefaultModel();
  private final Resource resource = data.createResource(RESOURCE);
  private final Property member = data.createProperty(MEMBER.iri());

  @ParameterizedTest
  @CsvSource({"0, 0", "1, 1", "10, 1", "11, 2", "20, 2", "25, 3"})
  @DisplayName("AC-1.1, AC-1.4 every member is on one page, and the last page has no next")
  void dividesMembers(int count, int pages) {
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      expected.add("https://example.org/m/%02d".formatted(i));
      resource.addProperty(member, data.createResource(expected.getLast()));
    }
    List<String> found = new ArrayList<>();

    for (int number = 1; number <= pages; number++) {
      MemberSelection page = select(number);
      found.addAll(uris(page));
      assertThat(page.hasMore()).isEqualTo(number < pages);
    }

    assertThat(found).isEqualTo(expected);
    assertThat(select(pages + 1).links()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.7 a value that the data source has twice is one member, on one page")
  void listsDuplicatesOnce() {
    for (int i = 0; i < 15; i++) {
      resource.addProperty(member, data.createResource("https://example.org/m/%02d".formatted(i)));
    }
    String link = "<" + MEMBER.iri() + "> ?member .";
    // As a store does that keeps the triple in two graphs and does not merge them
    String twice = "{ ?resource " + link + " } UNION { ?resource " + link + " }";
    List<String> found = new ArrayList<>();

    for (int number = 1; number <= 2; number++) {
      String query = ListQueries.page(MEMBER, number);
      String pattern = "WHERE { ?resource " + link;
      assertThat(query).contains(pattern);
      Graph answer = run(query.replace(pattern, "WHERE { " + twice));
      found.addAll(uris(select(answer, MEMBER, number)));
    }

    assertThat(found).hasSize(15).doesNotHaveDuplicates();
  }

  @Test
  @DisplayName("AC-2.4 texts and blank nodes are no members")
  void listsOnlyIris() {
    resource
        .addProperty(member, "a text")
        .addProperty(member, data.createResource())
        .addProperty(member, data.createResource("urn:example:a"));

    assertThat(uris(select(1))).containsExactly("urn:example:a");
  }

  @Test
  @DisplayName("AC-1.8 the member too many leaves no labels, and no other triple gets in")
  void leavesNothingOfNextMember() {
    for (int i = 0; i < 11; i++) {
      Resource value = data.createResource("https://example.org/m/%02d".formatted(i));
      resource.addProperty(member, value);
      value.addProperty(RDFS.label, "Member " + i, "en").addProperty(member, resource);
    }

    Graph answer = run(ListQueries.page(MEMBER, 1));
    MemberSelection page = select(answer, MEMBER, 1);

    assertThat(answer.size()).isEqualTo(22);
    assertThat(MemberSelection.labels(answer, RESOURCE, List.of(MEMBER), List.of(page)))
        .hasSize(10)
        .noneMatch(triple -> triple.getSubject().getURI().endsWith("10"));
    assertThat(run(ListQueries.members(MEMBER, 1, 11)).size()).isEqualTo(11);
  }

  @Test
  @DisplayName("A resource that is a member of its own list keeps its label, and no extra link")
  void listsItself() {
    resource.addProperty(RDFS.label, "itself").addProperty(member, resource);
    for (int i = 0; i < 10; i++) {
      resource.addProperty(member, data.createResource("https://example.org/m/" + i));
    }

    Graph answer = run(ListQueries.page(MEMBER, 1));
    MemberSelection page = select(answer, MEMBER, 1);

    assertThat(uris(page)).contains(RESOURCE).hasSize(10);
    assertThat(MemberSelection.labels(answer, RESOURCE, List.of(MEMBER), List.of(page)))
        .singleElement()
        .satisfies(
            triple -> assertThat(triple.getObject().getLiteralLexicalForm()).isEqualTo("itself"));
  }

  @Test
  @DisplayName("AC-1.6 members are in the order of code points, not of Java's strings")
  void ordersByCodePoint() {
    // U+FF21 is before U+1F600, whose first half in UTF-16 is before U+FF21
    for (String last : List.of("a", "Z", "é", "\uFF21", "\uD83D\uDE00")) {
      resource.addProperty(member, data.createResource("https://example.org/" + last));
    }

    MemberSelection page = select(run(ListQueries.members(MEMBER, 1, 11)), MEMBER, 1);

    assertThat(uris(page))
        .extracting(uri -> uri.substring("https://example.org/".length()))
        .containsExactly("Z", "a", "é", "\uFF21", "\uD83D\uDE00");
  }

  @Test
  @DisplayName("AC-1.1 unusual characters at the end of a page lose no member")
  void dividesUnusualMembers() {
    List<String> uris =
        List.of("urn:x:\uFF21", "urn:x:\uD83D\uDE00", "urn:x:\uFFFD", "urn:x:\uD83D\uDE01");
    uris.forEach(uri -> resource.addProperty(member, data.createResource(uri)));
    LargeProperty pairs = new LargeProperty("ex", "https://example.org/ns/", "member", 2);

    List<String> found = new ArrayList<>();
    for (int number = 1; number <= 2; number++) {
      found.addAll(uris(select(run(ListQueries.page(pairs, number)), pairs, number)));
    }

    assertThat(found).containsExactlyInAnyOrderElementsOf(uris);
  }

  @Test
  @DisplayName("A tenant can give a usual prefix another meaning")
  void keepsLabelsWithOtherPrefix() {
    resource.addProperty(member, data.createResource("urn:a").addProperty(RDFS.label, "A"));

    assertThat(
            run(ListQueries.page(
                    new LargeProperty("rdfs", "https://example.org/ns/", "member", 10), 1))
                .size())
        .isEqualTo(2);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://example.org/$metadata#",
        "https://example.org/$1/",
        "https://example.org/${name}/"
      })
  @DisplayName("AC-5.1 a namespace can have a dollar sign")
  void leavesOutMembersOfUnusualNamespace(String namespace) {
    LargeProperty property = new LargeProperty("ex", namespace, "member", 10);

    String query =
        ListQueries.withoutMembers(DescriptionQueries.SHIPPED.getFirst(), List.of(property));

    assertThat(query)
        .contains(
            "?property NOT IN (<" + namespace + "member>))\n    BIND (?resource AS ?subject)");
  }

  private MemberSelection select(int page) {
    return select(run(ListQueries.page(MEMBER, page)), MEMBER, page);
  }

  private MemberSelection select(Graph answer, LargeProperty property, int page) {
    return MemberSelection.of(
        answer,
        RESOURCE,
        property,
        () -> run(ListQueries.members(property, page, property.pageSize())));
  }

  private Graph run(String query) {
    try (var execution =
        QueryExecutionFactory.create(query.replace("?resource", "<" + RESOURCE + ">"), data)) {
      return execution.execConstruct().getGraph();
    }
  }

  private static List<String> uris(MemberSelection page) {
    return page.links().stream().map(link -> link.getObject().getURI()).toList();
  }
}
