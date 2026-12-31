package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shared.JenaException;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-2 and FR-3 of feature 003, rule by rule. Every document is also read by a standard JSON-LD
 * processor, which has to find the triples from which it was made.
 */
@ExtendWith(OutputCaptureExtension.class)
class JsonLdWriterTest {

  private static final String CONTEXT =
      """
      {"@context": {
        "@version": 1.1,
        "id": "@id",
        "type": {"@id": "@type", "@container": "@set"},
        "ex": "https://data.example.org/ns/example#",
        "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
        "xsd": "http://www.w3.org/2001/XMLSchema#",
        "Organisatie": "ex:Organisatie",
        "label": {"@id": "rdfs:label", "@container": ["@language", "@set"]},
        "titel": {"@id": "ex:titel", "@container": "@language"},
        "partner": {"@id": "ex:partner", "@type": "@id", "@container": "@set"},
        "adres": {"@id": "ex:adres", "@type": "@id", "@container": "@set"},
        "aantal": {"@id": "ex:aantal", "@type": "xsd:integer", "@container": "@set"},
        "sinds": {"@id": "ex:sinds", "@type": "xsd:date"},
        "code": {"@id": "ex:code", "@container": "@set"}
      }}
      """;

  private static final String PREFIXES =
      """
      PREFIX : <https://data.example.org/id/>
      PREFIX ex: <https://data.example.org/ns/example#>
      PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
      PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
      """;

  private static final String ID = "https://data.example.org/id/";
  private static final int UNLIMITED = 1_000_000;

  private final JsonLdWriter writer =
      new JsonLdWriter(JsonLdContext.parse(CONTEXT), JsonLdDocument.CONTEXT_URL);

  @Test
  @DisplayName("AC-1.1 the document refers to its context, and the resource is the first object")
  void resourceIsFirst() {
    JsonLdDocument document = write(":x ex:code 'a' . :aaa ex:code 'b' .");

    assertThat(document.json().propertyNames()).containsExactly("@context", "@graph");
    assertThat(document.json().get("@context")).isEqualTo(json("'%s'", JsonLdDocument.CONTEXT_URL));
    assertThat(document.object(0)).isEqualTo(json("{'id': '%sx', 'code': ['a']}", ID));
    assertThat(document.object(1)).isEqualTo(json("{'id': '%saaa', 'code': ['b']}", ID));

    assertThat(write(":x ex:code 'a' .").json().get("@graph").size()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-1.2 blank nodes are nested in place, without an id")
  void nestsBlankNodes() {
    assertThat(write(":x ex:adres [ ex:code 'a' ; ex:adres [ ex:code 'b' ] ] .").object(0))
        .isEqualTo(
            json("{'id': '%sx', 'adres': [{'code': ['a'], 'adres': [{'code': ['b']}]}]}", ID));
    // JSON-LD drops an empty object
    assertThat(write(":x ex:adres [] .").object(0).get("adres"))
        .isEqualTo(json("[{'id': '_:b0'}]"));
  }

  @Test
  @DisplayName("AC-1.3 a link is an object with an id, and with what is known about it")
  void nestsLinks() {
    assertThat(
            write(":x ex:partner :y . :y a ex:Organisatie ; rdfs:label 'Y'@nl .")
                .object(0)
                .get("partner"))
        .isEqualTo(json("[{'id': '%sy', 'type': ['Organisatie'], 'label': {'nl': ['Y']}}]", ID));
    assertThat(write(":x ex:partner :y .").object(0).get("partner"))
        .isEqualTo(json("[{'id': '%sy'}]", ID));
  }

  @Test
  @DisplayName("AC-1.4 other subjects follow by IRI, and refer to the resource with only its id")
  void writesOtherSubjects() {
    JsonLdDocument document =
        write(
            """
            :x ex:partner :nested ; ex:code 'a' . :nested ex:partner :x .
            :c ex:partner :x . :b ex:partner :c . [] ex:partner :x .
            """);

    JsonNode x = json("{'id': '%sx'}", ID);
    assertThat(document.json().get("@graph").size()).isEqualTo(4);
    assertThat(document.object(0).get("partner").get(0).get("partner").get(0)).isEqualTo(x);
    assertThat(document.object(1))
        .isEqualTo(
            json(
                "{'id': '%1$sb', 'partner': [{'id': '%1$sc', 'partner': [{'id': '%1$sx'}]}]}", ID));
    assertThat(document.object(2)).isEqualTo(json("{'id': '%sc', 'partner': [%s]}", ID, x));
    assertThat(document.object(3)).isEqualTo(json("{'partner': [%s]}", x));
  }

  @Test
  @DisplayName("AC-2.5 of feature 010: a term has an object of its own, and elsewhere only its id")
  void keepsTermsApart() {
    String rdf =
        """
        :x ex:partner ex:C .
        ex:A ex:partner ex:B ; ex:code 'a' .
        ex:B ex:partner ex:C , :other .
        ex:C ex:partner ex:B ; ex:adres [ ex:partner ex:A , ex:unknown ] .
        ex:D ex:list ( ex:A ex:B [ ex:partner ex:C ] ) .
        :other ex:partner ex:A ; ex:code 'o' .
        """;
    String terms = "https://data.example.org/ns/example#";
    for (JsonLdWriter each : List.of(writer, new JsonLdWriter())) {
      JsonLdDocument document =
          new JsonLdDocument(each.write(graph(rdf), List.of(ID + "x"), terms, UNLIMITED));

      List<String> objects = new ArrayList<>();
      document.json().get("@graph").forEach(object -> objects.add(object.get("id").asString()));
      assertThat(objects)
          .containsExactly(
              ID + "x", ID + "other", terms + "A", terms + "B", terms + "C", terms + "D");
      for (String term : List.of("A", "B", "C")) {
        String text = document.json().toString();
        String reference = "{\"id\":\"" + terms + term + "\"}";
        String start = "{\"id\":\"" + terms + term + "\"";
        // Once in full, and in all other places nothing but the id
        assertThat(count(text, start) - count(text, reference)).as(term).isEqualTo(1);
      }
      assertThat(document.graph(CONTEXT).isIsomorphicWith(graph(rdf))).isTrue();
    }
    // A resource that is no term is nested as before
    assertThat(
            new JsonLdDocument(writer.write(graph(rdf), List.of(ID + "x"), terms, UNLIMITED))
                .object(3)
                .toString())
        .contains("'code':['o']".replace('\'', '"'));
  }

  private static int count(String text, String part) {
    return (text.length() - text.replace(part, "").length()) / part.length();
  }

  @Test
  @DisplayName("AC-1.6 a list is one object, unless it is shared, not complete or in another list")
  void writesLists() {
    assertThat(write(":x ex:code ( 'a' 1 :y ( 'b' ) ) .").object(0).get("ex:code"))
        .isEqualTo(
            json(
                "[{'@list': ['a', {'@value': '1', '@type': 'xsd:integer'}, {'id': '%sy'}, {'%2$sfirst': ['b'], '%2$srest': [{'@list': []}]}]}]",
                ID, "http://www.w3.org/1999/02/22-rdf-syntax-ns#"));
    assertThat(write(":x ex:partner () .").object(0).get("ex:partner"))
        .isEqualTo(json("[{'@list': []}]"));

    String rdf = "PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> ";
    for (String notOne :
        new String[] {
          ":x ex:code _:l , 'a' ; ex:partner _:l . _:l rdf:first 'b' ; rdf:rest () .",
          ":x ex:code _:l . _:l rdf:first 'b' .",
          ":x ex:code _:l . _:l rdf:first 'b' , 'c' ; rdf:rest () .",
          ":x ex:code _:l . _:l rdf:first 'b' ; rdf:rest () ; ex:code 'c' .",
          ":x ex:code _:l . _:l rdf:first 'b' ; rdf:rest _:l .",
          ":x ex:code _:l . _:l rdf:first 'b' ; rdf:rest :y ."
        }) {
      assertThat(write(rdf + notOne).toString()).contains("rdf-syntax-ns#first");
    }
    // Holds itself through its member: nothing outside the circle refers to it
    write(rdf + ":x ex:code 'a' . _:m ex:code _:l . _:l rdf:first _:m ; rdf:rest () .");
    write(rdf + ":x ex:code 'a' . _:l rdf:first _:l ; rdf:rest () .");
  }

  @Test
  @DisplayName("AC-3.1 a list as a class is not lost, although it can only be written as nodes")
  void keepsListAsClass() {
    JsonLdDocument document = write(":x a ( ex:A ex:B ) , ex:Organisatie .");

    assertThat(document.object(0).get("type"))
        .containsExactlyInAnyOrder(json("'_:b0'"), json("'Organisatie'"));
    // Whichever of the blank nodes comes first
    assertThat(document.toString())
        .contains("{\"id\":\"_:b0\",\"http://www.w3.org/1999/02/22-rdf-syntax-ns#");
  }

  @Test
  @DisplayName("AC-2.1, AC-2.2, AC-2.4 one value has the shape of several; numbers stay text")
  void keepsShape() {
    assertThat(write(":x rdfs:label 'a'@nl ; ex:aantal 01 .").object(0))
        .isEqualTo(json("{'id': '%sx', 'label': {'nl': ['a']}, 'aantal': ['01']}", ID));

    JsonNode several =
        write(":x rdfs:label 'a'@nl , 'b'@en-GB , 'c' ; ex:titel 'd' ; ex:sinds '1.10'^^xsd:date .")
            .object(0);
    assertThat(several.get("label"))
        .isEqualTo(json("{'nl': ['a'], 'en-GB': ['b'], '@none': ['c']}"));
    assertThat(several.get("titel")).isEqualTo(json("{'@none': 'd'}"));
    assertThat(several.get("sinds")).isEqualTo(json("'1.10'"));
  }

  @Test
  @DisplayName("AC-2.3 a value of another kind than its term is under the prefixed name")
  void separatesKinds() {
    JsonNode object =
        write(":x ex:aantal 1 , 'veel' , 1.5 , 'x'@nl , :y ; rdfs:label :z ; ex:code 'a'@nl .")
            .object(0);

    assertThat(object.get("aantal")).isEqualTo(json("['1']"));
    assertThat(object.get("ex:aantal"))
        .containsExactlyInAnyOrder(
            json("'veel'"),
            json("{'@value': '1.5', '@type': 'xsd:decimal'}"),
            json("{'@value': 'x', '@language': 'nl'}"),
            json("{'id': '%sy'}", ID));
    assertThat(object.get("rdfs:label")).isEqualTo(json("[{'id': '%sz'}]", ID));
    assertThat(object.get("ex:code")).isEqualTo(json("[{'@value': 'a', '@language': 'nl'}]"));
    assertThat(object.has("label")).isFalse();
    assertThat(object.has("code")).isFalse();
  }

  @Test
  @DisplayName("AC-2.5 a term for one value takes several as an array, with one warning")
  void warnsForSeveralValues(CapturedOutput output) {
    assertThat(write(":x ex:sinds '2026-01-01'^^xsd:date .").object(0).get("sinds"))
        .isEqualTo(json("'2026-01-01'"));
    assertThat(output).doesNotContain("several values");

    String several =
        ":x ex:sinds '2026-01-01'^^xsd:date , '2027-01-01'^^xsd:date ; ex:titel 'a'@nl , 'b'@nl .";
    for (int i = 0; i < 2; i++) {
      JsonNode object = write(several).object(0);
      assertThat(object.get("sinds"))
          .containsExactlyInAnyOrder(json("'2026-01-01'"), json("'2027-01-01'"));
      assertThat(object.get("titel").get("nl")).containsExactlyInAnyOrder(json("'a'"), json("'b'"));
    }

    assertThat(output.toString().split("The term 'sinds' ")).hasSize(2);
    assertThat(output.toString().split("The term 'titel' ")).hasSize(2);
  }

  @Test
  @DisplayName("AC-2.6 without a term, a name has a prefix or is an IRI, and is always an array")
  void writesOtherNames() {
    JsonNode object =
        write(
                """
                :x ex:other 'a' ; <https://elsewhere.example/p> 'b' ; ex: 'c' ;
                  a ex:Organisatie , ex:Bedrijf , <https://elsewhere.example/C> .
                """)
            .object(0);

    assertThat(object.get("ex:other")).isEqualTo(json("['a']"));
    assertThat(object.get("https://elsewhere.example/p")).isEqualTo(json("['b']"));
    assertThat(object.get("https://data.example.org/ns/example#")).isEqualTo(json("['c']"));
    assertThat(object.get("type"))
        .containsExactlyInAnyOrder(
            json("'Organisatie'"), json("'ex:Bedrijf'"), json("'https://elsewhere.example/C'"));
  }

  @Test
  @DisplayName("AC-3.2 a blank node that is written more than once has an id each time")
  void identifiesRepeatedBlankNodes() {
    JsonNode shared = write(":x ex:adres _:a ; ex:other _:a . _:a ex:code 'a' .").object(0);
    assertThat(shared.get("adres")).isEqualTo(json("[{'id': '_:b0', 'code': ['a']}]"));
    assertThat(shared.get("ex:other")).isEqualTo(shared.get("adres"));

    // One reference, but within a resource that is nested twice
    JsonNode within =
        write(":x ex:partner :y ; ex:other :y . :y ex:adres [ ex:code 'a' ] .").object(0);
    assertThat(within.get("partner").get(0).get("adres"))
        .isEqualTo(json("[{'id': '_:b0', 'code': ['a']}]"));
    assertThat(within.get("ex:other")).isEqualTo(within.get("partner"));

    // As a class, it can only be a name
    assertThat(write(":x a _:c . _:c ex:code 'a' .").object(1))
        .isEqualTo(json("{'id': '_:b0', 'code': ['a']}"));
  }

  @Test
  @DisplayName("FR-2 a resource with a list is written in full once, and then with only its id")
  void doesNotRepeatLists() {
    JsonNode object =
        write(":x ex:partner :y , :z . :y ex:code ( 'a' ) . :z ex:adres :y .").object(0);

    String document = object.toString();
    assertThat(document.split("@list")).hasSize(2);
    assertThat(document.split("id/y\"")).hasSize(3);
  }

  @Test
  @DisplayName("AC-3.3 a circle ends where it comes back")
  void endsCircles() {
    JsonNode object =
        write(":x ex:partner :y . :y ex:partner :z . :z ex:partner :y , :x , :z .").object(0);

    assertThat(object.at("/partner/0/partner/0/partner"))
        .containsExactlyInAnyOrder(
            json("{'id': '%sy'}", ID), json("{'id': '%sx'}", ID), json("{'id': '%sz'}", ID));
    write(":x ex:partner :x ; ex:adres _:a . _:a ex:adres _:a , _:b . _:b ex:adres _:a .");
    write(
        ":x ex:code 'a' . _:a ex:adres _:b . _:b ex:adres _:a . :p ex:partner :q . :q ex:partner :p .");
  }

  @Test
  @DisplayName("FR-2 below ten levels there is only an id, with an object of its own for the rest")
  void cutsBelowTenLevels() {
    StringBuilder turtle = new StringBuilder(":x ex:adres _:n1 .");
    for (int level = 1; level < 25; level++) {
      turtle.append("_:n%d ex:adres _:n%d .".formatted(level, level + 1));
    }
    turtle.append("_:n25 ex:code 'end' .");

    JsonLdDocument document = write(turtle.toString());

    JsonNode object = document.object(0);
    for (int level = 1; level <= 11; level++) {
      object = object.get("adres").get(0);
    }
    assertThat(object).isEqualTo(json("{'id': '_:b0'}"));
    assertThat(document.object(1).get("id")).isEqualTo(json("'_:b0'"));
    assertThat(document.json().get("@graph").size()).isEqualTo(3);
  }

  @Test
  @DisplayName("FR-2 what is repeated beyond the bound has only an id")
  void boundsRepeating() {
    StringBuilder turtle = new StringBuilder(":y ex:code 'a' , 'b' , 'c' .");
    for (int i = 0; i < 10; i++) {
      turtle.append(":x ex:p%d :y .".formatted(i));
    }

    assertThat(write(turtle.toString(), UNLIMITED).toString().split("\"code\"")).hasSize(11);
    // The first one is free. The one that passes the bound is still written
    assertThat(write(turtle.toString(), 5).toString().split("\"code\"")).hasSize(4);
    assertThat(write(turtle.toString(), 0).toString().split("\"code\"")).hasSize(3);
  }

  @Test
  @DisplayName("FR-2 long text is repeated up to a bound, whatever the number of triples")
  void boundsRepeatedText() {
    String text = "a".repeat(1024 * 1024);
    StringBuilder turtle = new StringBuilder(":y ex:code '%s' .".formatted(text));
    for (int i = 0; i < 50; i++) {
      turtle.append(":x ex:p%d :y .".formatted(i));
    }
    Graph graph = graph(turtle.toString());

    JsonLdDocument document = new JsonLdDocument(writer.write(graph, List.of(ID + "x"), UNLIMITED));

    // The first one is free, four fit, and the one that passes the bound is still written. Only
    // numbers, because Surefire cannot report a failure with the document in it
    assertThat(document.toString().length() / text.length()).isEqualTo(6);
    assertThat(document.graph(CONTEXT).isIsomorphicWith(graph)).isTrue();
  }

  @Test
  @DisplayName("AC-3.5 unusual text, languages and datatypes come back as they were")
  void keepsUnusualText() {
    write(
        """
        :x ex:code "é \\" \\\\ \\n \\t \\u0001 😀 ex:code _:b0 @id https://example.org/" , "" ;
          ex:p "2026"^^ex:jaar , "{}"^^<http://www.w3.org/1999/02/22-rdf-syntax-ns#JSON> ,
            "x"^^<http://www.w3.org/1999/02/22-rdf-syntax-ns#HTML> , true , 1e0 , "a"@zh-Hant-TW .
        <https://data.example.org/id/é?a=b&c#d> ex:code "a" .
        """);
  }

  @Test
  @DisplayName("Text with a direction keeps it, though not every processor makes RDF of that")
  void keepsDirection() {
    Graph graph = graph(":x rdfs:label 'a'@ar--rtl .");

    assertThat(new JsonLdDocument(writer.write(graph, List.of(ID + "x"), UNLIMITED)).object(0))
        .isEqualTo(
            json(
                "{'id': '%sx', 'rdfs:label': [{'@value': 'a', '@language': 'ar', '@direction': 'rtl'}]}",
                ID));
  }

  @Test
  @DisplayName("AC-3.6 a prefix is off in a document with an IRI that would be taken for its name")
  void switchesPrefixOff() {
    for (String clash :
        new String[] {
          ":x ex:partner <ex:Organisatie> .",
          ":x a <ex:Organisatie> .",
          ":x <ex:p> 'a' .",
          ":x ex:p 'a'^^<ex:type> .",
          "<ex:Organisatie> ex:code 'a' . :x ex:code 'b' ."
        }) {
      JsonLdDocument document =
          write(clash + " :x ex:other 'a' ; ex:code 'c' ; a ex:Organisatie .");

      assertThat(document.json().get("@context"))
          .isEqualTo(json("['%s', {'ex': null}]", JsonLdDocument.CONTEXT_URL));
      assertThat(document.object(0).has("https://data.example.org/ns/example#other")).isTrue();
      assertThat(document.object(0).has("code")).isTrue();
    }
    assertThat(write(":x ex:partner <https://ex:80/> , <urn:ex:a> .").json().get("@context"))
        .isEqualTo(json("'%s'", JsonLdDocument.CONTEXT_URL));
  }

  @Test
  @DisplayName("AC-6.1 without a context, the document holds the prefixes of the description")
  void writesWithoutContext() {
    Graph graph = graph(":x rdfs:label 'a'@nl ; ex:partner :y ; a ex:Organisatie ; ex:q <urn:a> .");
    graph
        .getPrefixMapping()
        .setNsPrefixes(
            Map.of(
                "id", "https://example.org/id/",
                "type", "https://example.org/type/",
                "urn", "https://example.org/urn/",
                "a.b", "https://example.org/no-separator",
                "", "https://example.org/empty/"));

    JsonLdDocument document =
        new JsonLdDocument(new JsonLdWriter().write(graph, List.of(ID + "x"), UNLIMITED));

    assertThat(document.json().get("@context"))
        .isEqualTo(
            json(
                """
                {'id': '@id', 'type': {'@id': '@type', '@container': '@set'},
                 'a.b': {'@id': 'https://example.org/no-separator', '@prefix': true},
                 'ex': {'@id': 'https://data.example.org/ns/example#', '@prefix': true},
                 'rdfs': {'@id': 'http://www.w3.org/2000/01/rdf-schema#', '@prefix': true},
                 'xsd': {'@id': 'http://www.w3.org/2001/XMLSchema#', '@prefix': true}}
                """));
    assertThat(document.object(0))
        .isEqualTo(
            json(
                """
                {'id': '%1$sx', 'type': ['ex:Organisatie'],
                 'rdfs:label': [{'@value': 'a', '@language': 'nl'}],
                 'ex:partner': [{'id': '%1$sy'}], 'ex:q': [{'id': 'urn:a'}]}
                """,
                ID));
    assertThat(document.graph(CONTEXT).isIsomorphicWith(graph)).isTrue();
  }

  @Test
  @DisplayName("AC-3.1 the prefix '_' of a description is not used, because '_:' is a blank node")
  void doesNotUseUnderscoreAsPrefix() {
    Graph graph = graph(":x ex:naam 'a' ; a ex:Adres .");
    graph.getPrefixMapping().clearNsPrefixMap();
    graph.getPrefixMapping().setNsPrefix("_", "https://data.example.org/ns/example#");

    JsonLdDocument document =
        new JsonLdDocument(new JsonLdWriter().write(graph, List.of(ID + "x"), UNLIMITED));

    assertThat(document.json().get("@context").has("_")).isFalse();
    assertThat(document.graph(CONTEXT).isIsomorphicWith(graph)).as(document.toString()).isTrue();
  }

  @Test
  @DisplayName("A statement about a statement cannot be written, and is not left out silently")
  void refusesTripleTerms() {
    Graph graph = graph(":x ex:p <<( :a ex:b :c )>> .");

    assertThatThrownBy(() -> writer.write(graph, List.of(ID + "x"), UNLIMITED))
        .isInstanceOf(JenaException.class)
        .hasMessageContaining("triple term");
  }

  private JsonLdDocument write(String turtle) {
    return write(turtle, UNLIMITED);
  }

  /** Writes the description of {@code :x}, and checks that no triple is lost or added. */
  private JsonLdDocument write(String turtle, int maxRepeated) {
    Graph graph = graph(turtle);
    JsonLdDocument document =
        new JsonLdDocument(writer.write(graph, List.of(ID + "x"), maxRepeated));
    assertThat(document.graph(CONTEXT).isIsomorphicWith(graph)).as(document.toString()).isTrue();
    return document;
  }

  private static Graph graph(String turtle) {
    Graph graph = GraphFactory.createDefaultGraph();
    RDFParser.fromString(PREFIXES + turtle, Lang.TURTLE).parse(graph);
    return graph;
  }

  private static JsonNode json(String text, Object... values) {
    return JsonMapper.shared().readTree(text.replace('\'', '"').formatted(values));
  }
}
