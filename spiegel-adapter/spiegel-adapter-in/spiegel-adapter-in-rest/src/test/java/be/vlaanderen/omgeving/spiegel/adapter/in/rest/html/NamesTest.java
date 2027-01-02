package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PageConfiguration;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Story 2 of feature 005: which name something gets. */
class NamesTest {

  static final String PREFIXES =
      """
      PREFIX dct: <http://purl.org/dc/terms/>
      PREFIX ex: <https://example.org/ns/>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
      """;

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          rdfs:label "Een"@nl , "One"@en                        | Een    | nl
          rdfs:label "One"@en                                   | One    | en
          rdfs:label "One"@en , "1"                             | One    | en
          rdfs:label "Un"@fr , "1"                              | 1      |
          rdfs:label "Un"@fr                                    | Un     | fr
          rdfs:label "Een"@nl ; skos:prefLabel "Beter"@nl       | Beter  | nl
          rdfs:label "Een"@nl ; skos:prefLabel "One"@en         | Een    | nl
          rdfs:label "Een"@nl ; dct:title "Titel"@nl            | Een    | nl
          dct:title "Titel"@nl                                  | Titel  | nl
          rdfs:label "Tweede"@nl , "Eerste"@nl                  | Eerste | nl
          rdfs:label "" , "  "@nl , "One"@en                    | One    | en
          rdfs:label ""                                         | https://example.org/ns/x |
          rdfs:label ex:other                                   | https://example.org/ns/x |
          ex:other "Other"                                      | https://example.org/ns/x |
          """)
  @DisplayName("AC-2.1, AC-2.2 a resource has the best label of the description, or else its IRI")
  void namesResource(String statements, String text, String language) {
    Graph description = graph("ex:x " + statements + " .");

    Names names = new Names(description, LabelFiles.NONE, pages(Map.of()));

    assertThat(names.ofResource(uri("x")).text()).isEqualTo(new Text(text, language));
  }

  @Test
  @DisplayName("AC-2.3, AC-8.4 a property has its label from the first source that has one")
  void namesPropertyFromSources() {
    Graph own =
        graph("ex:a rdfs:label 'own a' . ex:b rdfs:label 'own b' . ex:c rdfs:label 'own c' .");
    Graph shared = graph("ex:c rdfs:label 'shared c' . ex:d rdfs:label 'shared d' .");
    Names names =
        new Names(
            graph("ex:a rdfs:label 'described a'@fr ."),
            graph("ex:a rdfs:label 'found a' . ex:b rdfs:label 'found b' ."),
            pages(Map.of("ex", "https://example.org/ns/"), own, shared));

    assertThat(List.of("a", "b", "c", "d", "e"))
        .extracting(name -> names.ofProperty(uri(name)).text().text())
        .containsExactly("described a", "found b", "own c", "shared d", "ex:e");
    // A class too, but a link always has a label or the full IRI
    assertThat(names.ofTerm(uri("d")).text().text()).isEqualTo("shared d");
    assertThat(names.ofTerm(uri("e")).text().text()).isEqualTo("https://example.org/ns/e");
    assertThat(names.ofResource(uri("d")).text().text()).isEqualTo("https://example.org/ns/d");
  }

  @ParameterizedTest
  @CsvSource({
    "https://example.org/ns/a, ex:a",
    "https://example.org/ns/deep/a, deep:a",
    "https://example.org/ns/other/a, https://example.org/ns/other/a",
    "https://example.org/ns/, https://example.org/ns/",
    "https://example.org/ns/a#b, https://example.org/ns/a#b",
    "https://example.org/ns/oppervlakte-é, ex:oppervlakte-é",
    "https://store.example/x, store:x",
    "https://twice.example/x, a:x",
    "https://elsewhere.example/x, https://elsewhere.example/x"
  })
  @DisplayName("AC-2.3 without a label: the longest prefix that fits, or else the full IRI")
  void shortens(String iri, String name) {
    Graph description = GraphMemFactory.createDefaultGraph();
    description.getPrefixMapping().setNsPrefix("store", "https://store.example/");
    description.getPrefixMapping().setNsPrefix("mine", "https://example.org/ns/");
    description.getPrefixMapping().setNsPrefix("", "https://elsewhere.example/");
    Map<String, String> prefixes =
        Map.of(
            "ex", "https://example.org/ns/",
            "deep", "https://example.org/ns/deep/",
            "b", "https://twice.example/",
            "a", "https://twice.example/");

    assertThat(new Names(description, LabelFiles.NONE, pages(prefixes)).shorten(iri))
        .isEqualTo(name);
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      value = {
        "https://example.org/a?b=c#d, true",
        "HTTP://example.org/é, true",
        "urn:example:a, false",
        "javascript:alert(1), false",
        "mailto:a@example.org, false",
        "https:a, false",
        "https://example.org/\"onclick=\"x, false",
        "https://example.org/a b, false"
      })
  @DisplayName("AC-2.5 only an http(s) IRI becomes a link, and what is no link shows its IRI")
  void linksOnlyToWeb(String iri, boolean linked) {
    Name named = Name.of(NodeFactory.createURI(iri), Text.plain("label"), LinkTarget.UNCHANGED);

    assertThat(named.href()).isEqualTo(linked ? iri : null);
    assertThat(named.showsIri()).isEqualTo(!linked);
    assertThat(named.title()).isNull();
    assertThat(
            Name.of(NodeFactory.createURI(iri), Text.plain(iri), LinkTarget.UNCHANGED).showsIri())
        .isFalse();
  }

  static PageConfiguration pages(Map<String, String> prefixes, Graph... labels) {
    return new PageConfiguration(
        List.of(Text.plain("Example")),
        new Languages(List.of("nl", "en")),
        prefixes,
        List.of(labels),
        LinkTarget.UNCHANGED,
        "1");
  }

  static Graph graph(String turtle) {
    Graph graph = GraphMemFactory.createDefaultGraphSameTerm();
    RDFParser.fromString(PREFIXES + turtle, Lang.TURTLE).parse(graph);
    return graph;
  }

  private static Node uri(String name) {
    return NodeFactory.createURI("https://example.org/ns/" + name);
  }
}
