package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContext.Term;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.XSD;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** FR-3 of feature 003: what a context may hold, and what SPieGeL understands of it. */
class JsonLdContextTest {

  private static final String NS = "https://data.example.org/ns/example#";

  private static final String ENTRIES =
      """
      "@version": 1.1,
      "id": "@id",
      "type": { "@id": "@type", "@container": "@set" },
      "Adres": "ex:Adres",
      "datum": "xsd:date",
      "Concept": "http://www.w3.org/2004/02/skos/core#Concept",
      "label": { "@id": "rdfs:label", "@container": ["@language", "@set"] },
      "title": { "@id": "ex:title", "@container": "@language" },
      "adres": { "@id": "ex:adres", "@type": "@id", "@container": "@set" },
      "opvolger": { "@id": "ex:opvolger", "@type": "@id" },
      "sinds": { "@id": "ex:sinds", "@type": "xsd:date" },
      "werknemers": { "@id": "ex:aantal", "@type": "xsd:integer", "@container": ["@set"] },
      "aantal-tekst": { "@id": "ex:aantal", "@container": "@set" },
      "code": { "@id": "deel:code", "@type": "xsd:string" },
      "urn-code": { "@id": "urn:example:code" },
      "deel": "ex:deel/",
      "ex": "https://data.example.org/ns/example#",
      "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
      "xsd": "http://www.w3.org/2001/XMLSchema#"
      """;

  @Test
  @DisplayName("FR-3 a term is found by its predicate and the kind of the value")
  void knowsPredicates() {
    JsonLdContext context = context(ENTRIES);

    assertThat(context.term("http://www.w3.org/2000/01/rdf-schema#label", ValueKind.LANGUAGE))
        .isEqualTo(new Term("label", true));
    assertThat(context.term(NS + "title", ValueKind.LANGUAGE)).isEqualTo(new Term("title", false));
    assertThat(context.term(NS + "adres", ValueKind.LINK)).isEqualTo(new Term("adres", true));
    assertThat(context.term(NS + "sinds", ValueKind.datatype(XSD.date.getURI())))
        .isEqualTo(new Term("sinds", false));
    assertThat(context.term(NS + "aantal", ValueKind.datatype(XSD.integer.getURI())))
        .isEqualTo(new Term("werknemers", true));
    assertThat(context.term(NS + "aantal", ValueKind.TEXT))
        .isEqualTo(new Term("aantal-tekst", true));
    // The prefix is itself a prefixed name, and defined after it is used
    assertThat(context.term(NS + "deel/code", ValueKind.TEXT)).isEqualTo(new Term("code", false));
    assertThat(context.term("urn:example:code", ValueKind.TEXT))
        .isEqualTo(new Term("urn-code", false));

    assertThat(context.term(NS + "aantal", ValueKind.LINK)).isNull();
    assertThat(context.term(NS + "sinds", ValueKind.TEXT)).isNull();
    assertThat(context.term(NS + "Adres", ValueKind.TEXT)).isNull();
  }

  @Test
  @DisplayName("FR-3 the names of classes and datatypes, and the prefixes")
  void knowsNamesAndPrefixes() {
    JsonLdContext context = context(ENTRIES);

    assertThat(context.names())
        .containsOnlyKeys(
            NS + "Adres", XSD.date.getURI(), "http://www.w3.org/2004/02/skos/core#Concept")
        .containsEntry(NS + "Adres", "Adres");
    assertThat(context.prefixes())
        .containsOnlyKeys("ex", "deel", "rdfs", "xsd")
        .containsEntry("deel", NS + "deel/");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  @DisplayName("FR-3 a standard processor understands every term as SPieGeL does")
  void agreesWithStandardProcessor(String entry, Node predicate, Node value) {
    String document =
        "{\"@context\": {%s}, \"id\": \"urn:example:a\", %s}".formatted(ENTRIES, entry);
    Graph graph = GraphFactory.createDefaultGraph();
    RDFParser.fromString(document, Lang.JSONLD).parse(graph);

    assertThat(graph.find().toList())
        .containsExactly(Triple.create(NodeFactory.createURI("urn:example:a"), predicate, value));
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> agreesWithStandardProcessor() {
    Node b = NodeFactory.createURI("urn:example:b");
    Node nl = NodeFactory.createLiteralLang("x", "nl");
    Node text = NodeFactory.createLiteralString("x");
    return Stream.of(
        arguments("'type': ['Adres']", RDF.type.getURI(), NodeFactory.createURI(NS + "Adres")),
        arguments("'label': {'nl': ['x']}", "http://www.w3.org/2000/01/rdf-schema#label", nl),
        arguments("'title': {'@none': 'x'}", NS + "title", text),
        arguments("'adres': [{'id': 'urn:example:b'}]", NS + "adres", b),
        arguments("'opvolger': {'id': 'urn:example:b'}", NS + "opvolger", b),
        arguments("'sinds': '2026-12-28'", NS + "sinds", typed("2026-12-28", XSD.date.getURI())),
        arguments("'werknemers': ['01']", NS + "aantal", typed("01", XSD.integer.getURI())),
        arguments("'aantal-tekst': ['x']", NS + "aantal", text),
        arguments("'code': 'x'", NS + "deel/code", text),
        arguments("'urn-code': 'x'", "urn:example:code", text),
        arguments(
            "'ex:q': [{'@value': '2026-12-28', '@type': 'datum'}]",
            NS + "q",
            typed("2026-12-28", XSD.date.getURI())),
        arguments("'deel:q': ['x']", NS + "deel/q", text));
  }

  private static org.junit.jupiter.params.provider.Arguments arguments(
      String entry, String predicate, Node value) {
    return org.junit.jupiter.params.provider.Arguments.of(
        entry.replace('\'', '"'), NodeFactory.createURI(predicate), value);
  }

  private static Node typed(String text, String datatype) {
    return NodeFactory.createLiteralDT(
        text, org.apache.jena.datatypes.TypeMapper.getInstance().getSafeTypeByName(datatype));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '\0',
      textBlock =
          """
          "@vocab": "https://example.org/"                               | '@vocab' is not supported
          "@base": "https://example.org/"                                | '@base' is not supported
          "@language": "nl"                                              | '@language' is not supported
          "@import": "https://example.org/context.jsonld"                | '@import' is not supported
          "@version": 1.0                                                | '@version' must be 1.1
          "x": null                                                      | 'x' has no definition
          "x": 5                                                         | 'x' has no definition
          "x": "@value"                                                  | 'x' cannot be another name for '@value'
          "x": "@id"                                                     | 'x' cannot be another name for '@id'
          "x": {"@id": "@type"}                                          | 'x' cannot be another name for '@type'
          "x": {"@type": "@id"}                                          | 'x' has no '@id'
          "x": {"@id": "ex:x", "@context": {}}                           | 'x' uses '@context', which is not supported
          "x": {"@id": "ex:x", "@language": "nl"}                        | 'x' uses '@language', which is not supported
          "x": {"@reverse": "ex:x"}                                      | 'x' uses '@reverse', which is not supported
          "x": {"@id": "ex:x", "@type": "@vocab"}                        | 'x' has the type '@vocab', which is not supported
          "x": {"@id": "ex:x", "@type": "@json"}                         | 'x' has the type '@json', which is not supported
          "x": {"@id": "ex:x", "@type": 5}                               | the '@type' of 'x' is not text
          "x": {"@id": "ex:x", "@type": "rdf:langString"}                | 'x' needs the container '@language' instead of the type
          "x": {"@id": "ex:x", "@container": "@list"}                    | 'x' has the container '@list', which is not supported
          "x": {"@id": "ex:x", "@container": []}                         | 'x' has an empty container
          "x": {"@id": "ex:x", "@container": "@language", "@type": "@id"} | 'x' has both a type and the container '@language'
          "x": {"@id": "rdf:type", "@type": "@id"}                       | 'x' stands for rdf:type, for which there is 'type'
          "x": "Adres"                                                   | 'Adres', in the definition of 'x', is not an IRI or a prefixed name
          "x": "foo:Adres"                                               | the prefix 'foo', in the definition of 'x', is not defined
          "x": "A:b"                                                     | 'A', in the definition of 'x', is not a prefix
          "x": "https://example.org/a b"                                 | 'https://example.org/a b', in the definition of 'x', is not an IRI
          "x": "y:a/", "y": "x:b/"                                       | is defined by itself
          "urn": "https://example.org/urn/"                              | 'urn' cannot be a prefix, because it is a common scheme
          "https": "https://example.org/"                                | 'https' cannot be a prefix, because it is a common scheme
          "_": "https://example.org/"                                    | '_' cannot be a name, because '_:' starts a blank node
          "a:b": "ex:b"                                                  | 'a:b' is not a name of letters, digits, '_', '-' and '.'
          "": "ex:b"                                                     | '' is not a name of letters, digits, '_', '-' and '.'
          "x": "ex:A"                                                    | 'A' and 'x' stand for the same IRI
          "x": {"@id": "ex:p", "@type": "@id"}                           | 'p' and 'x' stand for the same predicate and kind of value
          "x": {"@id": "ex:t"}                                           | 't' and 'x' stand for the same predicate and kind of value
          "x": {"@id": "ex:x"}, "x": {"@id": "ex:y"}                     | not valid JSON (line 6
          """)
  @DisplayName("AC-4.4 what is not supported, wrong or ambiguous is refused, with the reason")
  void refuses(String entry, String reason) {
    assertRefused(
        """
        {"@context": {"id": "@id", "type": {"@id": "@type", "@container": "@set"},
        "ex": "https://data.example.org/ns/example#", "A": "ex:A",
        "rdf": "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
        "p": {"@id": "ex:p", "@type": "@id", "@container": "@set"},
        "t": {"@id": "ex:t", "@container": "@language"},
        %s}}
        """
            .formatted(entry),
        reason);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '\0',
      textBlock =
          """
          {                                                        | not valid JSON (line 1
          {"@context": {}} {}                                      | not valid JSON
          []                                                       | not an object with only '@context'
          {}                                                       | not an object with only '@context'
          {"@context": {}, "id": "x"}                              | not an object with only '@context'
          {"@context": "https://example.org/context.jsonld"}       | refers to another context
          {"@context": ["https://example.org/context.jsonld", {}]} | refers to another context
          {"@context": {"type": {"@id": "@type", "@container": "@set"}}} | 'id' must be "@id"
          {"@context": {"id": "@id"}}                              | 'type' must be {"@id": "@type", "@container": "@set"}
          {"@context": {"id": "@id", "type": "@type"}}             | 'type' must be {"@id": "@type", "@container": "@set"}
          """)
  @DisplayName("AC-4.4 a file that is not one context with 'id' and 'type' is refused")
  void refusesFile(String text, String reason) {
    assertRefused(text, reason);
  }

  private static void assertRefused(String text, String reason) {
    assertThatThrownBy(() -> JsonLdContext.parse(text))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(reason);
  }

  private static JsonLdContext context(String entries) {
    return JsonLdContext.parse("{\"@context\": {" + entries + "}}");
  }
}
