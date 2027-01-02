package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import be.vlaanderen.omgeving.spiegel.model.Hydra;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Story 1 of feature 005: what is on the page of a resource, and in which order. */
class DescriptionLayoutTest {

  static final Languages LANGUAGES = new Languages(List.of("nl", "en"));
  static final SpResource RESOURCE =
      new SpResource(
          "https://example.org",
          "/ns",
          "x",
          "https://example.org/doc/x",
          Map.of(),
          "endpoint",
          List.of(
              new ResourceList(
                  "https://example.org/ns/member",
                  "https://example.org/doc/x?_property=ex:member",
                  "https://example.org/doc/x?_property=ex:member&_page=")));

  @Test
  @DisplayName("AC-1.7 type and names first, then the others by name, without regard to case")
  void ordersProperties() {
    var layout =
        layout(
            """
            ex:x ex:Zebra 1 ; ex:appel 1 ; ex:Beer 1 ; ex:p 1 ; ex:école 1 ;
              dct:title "t" ; rdfs:label "l" ; skos:prefLabel "p" ; a ex:Thing .
            ex:p rdfs:label "cirkel"@nl .
            """);

    assertThat(layout.properties())
        .extracting(property -> property.name().text().text())
        .containsExactly(
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",
            "skos:prefLabel",
            "rdfs:label",
            "dct:title",
            "cirkel",
            "ex:appel",
            "ex:Beer",
            "ex:école",
            "ex:Zebra");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "10 , 9 , 9.5 , -1 , 1e1                      | -1 9 9.5 10 1e1",
        "10 , 'a' , 2                                 | 2 10 a",
        "'b'@en , 'z'@nl , 'a' , 'c'@fr , 'a'@en      | z a b a c",
        "'B' , 'a' , 'É' , 'f' , 'e'                  | a B e É f",
        "'2026-02-01' , '2025-12-31' , '2026-01-15'   | 2025-12-31 2026-01-15 2026-02-01",
        "'NaN'^^<http://www.w3.org/2001/XMLSchema#double> , 1 | 1 NaN",
        "ex:b , 'text' , ex:a , ex:named              | text ex:a-iri ex:b-iri named",
      })
  @DisplayName("AC-1.7 numbers by size, then texts by language and name, then links by name")
  void ordersValues(String values, String expected) {
    var layout = layout("ex:x ex:p " + values + " . ex:named rdfs:label 'named' .");

    assertThat(layout.properties().getFirst().values())
        .extracting(
            value ->
                value.literal() != null
                    ? value.literal().text().text()
                    : value
                        .link()
                        .text()
                        .text()
                        .replaceAll("https://example.org/ns/(.*)", "ex:$1-iri"))
        .containsExactly(expected.split(" "));
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      value = {
        "'a'@nl, a, nl,",
        "'a', a,,",
        "1.50, 1.50,,",
        "'2026-01-15'^^xsd:date, 2026-01-15,,",
        "true, true,,",
        "'x'^^xsd:anyURI, x,, xsd:anyURI",
        "'POINT (1 2)'^^<urn:example:wkt>, POINT (1 2),, urn:example:wkt",
        "`'  a\\n b'`, `  a\\n b`,,",
      })
  @DisplayName("AC-1.3 a value is as in the data, with its language or its datatype")
  void showsLiterals(String value, String text, String language, String datatype) {
    var literal =
        layout("PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> ex:x ex:p " + value + " .")
            .properties()
            .getFirst()
            .values()
            .getFirst()
            .literal();

    assertThat(literal)
        .isEqualTo(
            new Value.Literal(new Text(text.replace("\\n", "\n"), language), datatype, null));
  }

  @Test
  @DisplayName("AC-1.4 blank nodes are nested, and one that comes back is a reference")
  void nestsBlankNodes() {
    var layout =
        layout(
            """
            ex:x ex:address _:a ; ex:other _:a , [] .
            _:a ex:city [ rdfs:label "City" ; ex:back _:a ] .
            """);

    Value.Nested address = layout.properties().getFirst().values().getFirst().nested();
    Value.Nested city = address.properties().getFirst().values().getFirst().nested();
    assertThat(property(city.properties(), "ex:back").values())
        .containsExactly(Value.of(new Value.Reference(null, address.anchor())));
    assertThat(property(layout.properties(), "ex:other").values())
        .containsExactlyInAnyOrder(
            Value.of(new Value.Reference(null, address.anchor())),
            Value.of(new Value.Nested("b3", List.of())));
    assertThat(layout.sections()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.4 what is nested too deep gets a section of its own, to which the page refers")
  void cutsDeepNesting() {
    StringBuilder turtle = new StringBuilder("ex:x ex:p _:n1 .\n");
    for (int i = 1; i < 25; i++) {
      turtle.append("_:n%d ex:p _:n%d . ".formatted(i, i + 1));
    }

    var layout = layout(turtle + "_:n25 ex:p 'the end' .");

    assertThat(layout.sections()).hasSize(2);
    List<String> anchors = new ArrayList<>();
    List<Property> level = layout.properties();
    int depth = 0;
    while (level.getFirst().values().getFirst().reference() == null) {
      level = level.getFirst().values().getFirst().nested().properties();
      depth++;
    }
    anchors.add(level.getFirst().values().getFirst().reference().anchor());
    assertThat(depth).isEqualTo(10);
    assertThat(layout.sections().getFirst().anchor()).isEqualTo(anchors.getFirst());
    assertThat(layout.sections().getLast().toString()).contains("the end");
  }

  @Test
  @DisplayName("FR-2 a list is shown as its members, in their own order")
  void showsLists() {
    var layout = layout("ex:x ex:steps ( 'b' 'a' [ ex:p 1 ] ) ; ex:none () .");

    List<Value> items = property(layout.properties(), "ex:steps").values().getFirst().items();
    assertThat(items).hasSize(3);
    assertThat(items.get(0).literal().text().text()).isEqualTo("b");
    assertThat(items.get(1).literal().text().text()).isEqualTo("a");
    assertThat(items.get(2).nested().properties()).hasSize(1);
    assertThat(property(layout.properties(), "ex:none").values().getFirst().items()).isEmpty();
    assertThat(layout.sections()).isEmpty();
  }

  @Test
  @DisplayName("AC-1.5 other subjects get a section, except those with only a label and a type")
  void addsSections() {
    var layout =
        layout(
            """
            ex:x ex:p ex:linked , ex:described ; a ex:Thing .
            ex:Thing rdfs:label "Thing" .
            ex:linked rdfs:label "Linked" ; a ex:Thing .
            ex:described rdfs:label "Described" ; ex:p 1 .
            ex:refers ex:p ex:x .
            ex:alone rdfs:label "Alone" .
            ex:p rdfs:label "Property" ; a ex:Thing .
            ex:unused rdfs:label "Unused" ; a ex:Thing .
            <https://example.org/doc/x> dct:title "The document" .
            [] rdfs:label "Nameless" ; ex:p ex:x .
            """);

    assertThat(layout.sections())
        .extracting(
            section ->
                section.name() == null ? section.label().text() : section.name().text().text())
        .containsExactly(
            "The document",
            "Alone",
            "Described",
            "https://example.org/ns/refers",
            "Unused",
            "Nameless");
  }

  @Test
  @DisplayName("AC-1.2 what SPieGeL has added itself is left out, and nothing that looks like it")
  void leavesOutOwnStatements() {
    String foaf = "http://xmlns.com/foaf/0.1/";
    var layout =
        layout(
            """
            PREFIX foaf: <%s>
            PREFIX hydra: <%s>
            ex:x foaf:page <https://example.org/doc/x> , ex:page ; ex:member ex:a ;
              hydra:collection <https://example.org/doc/x?_property=ex:member> , ex:own .
            <https://example.org/doc/x> foaf:primaryTopic ex:x ;
              a <https://w3id.org/spiegel/ns#IncompleteDescription> .
            <https://example.org/doc/x?_property=ex:member> a hydra:Collection ;
              hydra:memberAssertion [ hydra:subject ex:x ; hydra:property ex:member ] .
            """
                .formatted(foaf, Hydra.NAMESPACE));

    assertThat(layout.sections()).isEmpty();
    assertThat(layout.properties().stream().flatMap(property -> property.values().stream()))
        .extracting(value -> value.link().iri().replace("https://example.org/ns/", ""))
        .containsExactlyInAnyOrder("page", "a", "own");
  }

  @Test
  @DisplayName("AC-4.1 a property with more values has the URL of its list, also without values")
  void linksToList() {
    var layout =
        layout("ex:x ex:member ex:a ; ex:p ex:b .", Set.of("https://example.org/ns/member"));

    assertThat(property(layout.properties(), "ex:member").list())
        .isEqualTo("https://example.org/doc/x?_property=ex:member");
    assertThat(property(layout.properties(), "ex:p").list()).isNull();
    var without = layout("ex:x ex:p ex:b .", Set.of("https://example.org/ns/member"));
    assertThat(property(without.properties(), "ex:member").values()).isEmpty();
  }

  @Test
  @DisplayName("FR-2 a statement about a statement is shown as text")
  void showsTripleTerms() {
    var layout = layout("ex:x ex:p <<( ex:a ex:b 'c' )>> .");

    assertThat(layout.properties().getFirst().values().getFirst().other())
        .startsWith("<<( <https://example.org/ns/a> <https://example.org/ns/b> \"c\"");
  }

  @Test
  @DisplayName("FR-3 the terms without a label, first the properties and then the classes")
  void findsUnnamedTerms() {
    Graph graph = NamesTest.graph("ex:x ex:q 1 ; ex:p 1 ; a ex:A , ex:B . ex:q rdfs:label 'q' .");

    assertThat(
            DescriptionLayout.unnamedTerms(graph, new OwnStatements(graph, RESOURCE)).stream()
                .map(iri -> iri.replaceAll(".*[/#]", ""))
                .collect(Collectors.joining(" ")))
        .isEqualTo("type label p A B");
  }

  @Test
  @DisplayName("014 AC-2.2, AC-3.1 every term has its name as an anchor, which no other can have")
  void givesTermsAnchors() {
    Graph graph =
        NamesTest.graph(
            "ex:x ex:p ex:b1 , [ ex:q 1 ] , [ ex:q 2 ] . ex:b1 rdfs:label 'only named' ."
                + " ex:content ex:q 1 . <https://example.org/other#a> ex:q 1 .");

    DescriptionLayout layout = layout(graph, Set.of(), "https://example.org/ns/");

    assertThat(layout.sections())
        .extracting(Section::anchor)
        .containsExactly("b1", "content", null);
    assertThat(nestedAnchors(layout)).containsExactly("^b1", "^b2");
    assertThat(layout.ownAnchor("content")).isEqualTo("^content");
  }

  @Test
  @DisplayName("014 AC-3.3 without terms the anchors are as before")
  void keepsAnchorsWithoutTerms() {
    DescriptionLayout layout = layout("ex:x ex:p [ ex:q 1 ] , [ ex:q 2 ] . ex:y ex:q 1 .");

    assertThat(layout.sections()).extracting(Section::anchor).containsExactly((String) null);
    assertThat(nestedAnchors(layout)).containsExactly("b1", "b2");
    assertThat(layout.ownAnchor("content")).isEqualTo("content");
  }

  @Test
  @DisplayName("014 AC-1.3, AC-3.2 an anchor has the form that a browser finds, and is there once")
  void encodesAnchors() {
    String terms = "https://example.org/ns/";
    Graph graph = NamesTest.graph("ex:x ex:q 1 .");
    for (String fragment : List.of("é", "%C3%A9", "a%2Fb", "é𝄞%2Fb", "%C3%A9%F0%9D%84%9E%2Fb")) {
      graph.add(NodeFactory.createURI(terms + fragment), uri("q"), uri("x"));
    }

    assertThat(layout(graph, Set.of(), terms).sections())
        .extracting(section -> section.name().iri().substring(terms.length()), Section::anchor)
        .containsExactlyInAnyOrder(
            tuple("é", "é"),
            tuple("%C3%A9", "%C3%A9"),
            tuple("a%2Fb", "a%2Fb"),
            tuple("%C3%A9%F0%9D%84%9E%2Fb", "%C3%A9%F0%9D%84%9E%2Fb"),
            tuple("é𝄞%2Fb", null));
  }

  @Test
  @DisplayName("014 AC-1.4 a vocabulary with an empty fragment has no anchor")
  void givesEmptyFragmentNoAnchor() {
    Graph graph = NamesTest.graph("ex:x ex:q 1 . <https://example.org/ns/> ex:q 1 .");

    assertThat(layout(graph, Set.of(), "https://example.org/ns/").sections())
        .extracting(Section::anchor)
        .containsExactly((String) null);
  }

  private static List<String> nestedAnchors(DescriptionLayout layout) {
    return property(layout.properties(), "ex:p").values().stream()
        .filter(value -> value.nested() != null)
        .map(value -> value.nested().anchor())
        .toList();
  }

  private static Property property(List<Property> properties, String name) {
    return properties.stream()
        .filter(property -> property.name().text().text().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private static DescriptionLayout layout(String turtle) {
    return layout(turtle, Set.of());
  }

  private static DescriptionLayout layout(String turtle, Set<String> continued) {
    return layout(NamesTest.graph(turtle), continued);
  }

  static DescriptionLayout layout(Graph graph, Set<String> continued) {
    return layout(graph, continued, null);
  }

  static DescriptionLayout layout(Graph graph, Set<String> continued, String terms) {
    Names names =
        new Names(graph, LabelFiles.NONE, NamesTest.pages(Map.of("ex", "https://example.org/ns/")));
    return new DescriptionLayout(
        graph, RESOURCE, terms, new OwnStatements(graph, RESOURCE), continued, names, LANGUAGES);
  }

  static Node uri(String name) {
    return NodeFactory.createURI("https://example.org/ns/" + name);
  }
}
