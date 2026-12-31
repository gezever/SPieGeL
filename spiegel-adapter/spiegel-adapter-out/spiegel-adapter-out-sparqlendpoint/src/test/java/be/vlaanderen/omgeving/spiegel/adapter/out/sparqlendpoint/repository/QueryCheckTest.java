package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.QueryCheck.CheckedQuery;
import be.vlaanderen.omgeving.spiegel.model.QueryForm;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException.Reason;
import java.util.Map;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.Syntax;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class QueryCheckTest {

  private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
  private static final String EX = "https://example.org/ns/";

  private final QueryCheck check = new QueryCheck(Map.of("skos", SKOS, "ex", EX, "", "urn:none:"));

  @ParameterizedTest
  @DisplayName("AC-1.4: a relative prefix does not show where SPieGeL runs")
  @CsvSource(
      delimiter = '|',
      value = {
        "PREFIX : <#>                            | ",
        "PREFIX : <>                             | ",
        "PREFIX : <a/b#>                         | ",
        "PREFIX : </a#>                          | ",
        "PREFIX : <//h/a#>                       | ",
        "BASE <a/> PREFIX : <#>                  | ",
        "BASE <http://h/a/> PREFIX : <#>         | http://h/a/#",
        "BASE <http://h/a/> PREFIX : <//other/b> | http://other/b",
        "PREFIX : <urn:own:>                     | urn:own:"
      })
  void leavesOutRelativePrefixes(String declarations, String namespace) {
    String query = declarations + " CONSTRUCT { :a :b :c } { }";

    CheckedQuery checked = check.check(query);

    assertThat(checked.text()).isEqualTo(query);
    assertThat(checked.prefixes()).isEqualTo(namespace == null ? Map.of() : Map.of("", namespace));
  }

  /** Whoever finds another way to write a {@code SERVICE} adds it here. */
  @ParameterizedTest
  @DisplayName("AC-5.1: SERVICE is refused wherever it is")
  @ValueSource(
      strings = {
        "SELECT * { $ }",
        "SELECT * { { SELECT * { $ } } }",
        "SELECT * { ?s ?p ?o FILTER EXISTS { $ } }",
        "SELECT * { ?s ?p ?o FILTER NOT EXISTS { $ } }",
        "SELECT * { ?s ?p ?o MINUS { $ } }",
        "SELECT * { ?s ?p ?o OPTIONAL { $ } }",
        "SELECT * { { ?s ?p ?o } UNION { $ } }",
        "SELECT * { BIND(EXISTS { $ } AS ?x) }",
        "SELECT (EXISTS { $ } AS ?x) { }",
        "SELECT ?s { ?s ?p ?o } GROUP BY ?s HAVING (EXISTS { $ })",
        "SELECT ?s { ?s ?p ?o } ORDER BY (EXISTS { $ })",
        "SELECT ?e { ?s ?p ?o } GROUP BY (EXISTS { $ } AS ?e)",
        "SELECT (SUM(IF(EXISTS { $ },1,0)) AS ?e) { ?s ?p ?o }",
        "SELECT * { ?s ?p ?o FILTER EXISTS { ?s ?p ?o FILTER EXISTS { $ } } }",
        "SELECT * { ?s ?p ?o FILTER EXISTS { { SELECT * { $ } } } }",
        "CONSTRUCT { ?s ?p ?o } WHERE { $ }",
        "DESCRIBE ?s WHERE { $ }",
        "ASK { $ }",
        "SELECT * { GRAPH ?g { $ } }",
        "SELECT * { ?s ?p ?g SERVICE SILENT ?g { ?s ?p ?o } }",
        "SELECT * { sErViCe <http://h/s> { ?s ?p ?o } }",
        "SELECT * { \\u0053ERVICE <http://h/s> { ?s ?p ?o } }",
        "SELECT * { # comment\r$ }",
        "SELECT * { ?s ?p '#' . $ }",
        "SELECT * { ?s ?p ?o # \\u000a . $ }",
        // Jena reads no SERVICE in these, but a data source might
        "SELECT * { ?s ?p ?o # \\U0000000A SERVICE <http://h/s> { ?s ?p ?o }\n }",
        "SELECT * { ?s ?p \"\\U00000022 . $ #\" }",
        "SELECT * { ?s ?p \"\\U00000022 . \\U00000053ERVI\\U00000043E <x> {} #\" }"
      })
  void refusesService(String query) {
    assertThat(refused(query.replace("$", "SERVICE <http://h/s> { ?s ?p ?o }")).reason())
        .isEqualTo(Reason.SERVICE);
  }

  @ParameterizedTest
  @DisplayName("AC-5.2: the word service may be in a text, a comment or a name")
  @ValueSource(
      strings = {
        "SELECT * { ?s ?p ?o } # SERVICE <x> {}",
        "SELECT * { ?s ?p \"SERVICE <x> {}\" }",
        "SELECT * { ?s ?p '''\nSERVICE <x> {}''' }",
        "SELECT ?service { ?service ?SERVICE $service }",
        "SELECT * { ?s skos:service skos:SERVICE }",
        "PREFIX service: <http://x/> SELECT * { ?s service:SERVICE ?o }",
        "SELECT * { <http://x/SERVICE> ?p _:service }",
        "SELECT * { ?s ?p \"x\"@service }",
        "SELECT * { ?s ?p \"SERVICE caf\\u00e9\" }"
      })
  void allowsTheWordService(String query) {
    assertThat(check.check(query).form()).isEqualTo(QueryForm.SELECT);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "SELECT * { ?s ?p ?o } | SELECT",
        "ask { ?s ?p ?o } | ASK",
        "CONSTRUCT WHERE { ?s ?p ?o } | CONSTRUCT",
        "DESCRIBE <http://x/y> | DESCRIBE",
        "SELECT * FROM <http://h/> { ?s ?p ?o } | SELECT",
        "SELECT * { BIND(<http://f/x>(1) AS ?x) } | SELECT"
      })
  void tellsTheForm(String query, QueryForm form) {
    assertThat(check.check(query).form()).isEqualTo(form);
    assertThat(check.check(query).text()).isEqualTo(query);
  }

  @ParameterizedTest
  @DisplayName("AC-4.1: an error has its place, where that is known")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "SELECT * { ?s ?p }                    | SYNTAX         | 1    | 18",
        "SELECT * {~ ?s foaf:name ?o }         | UNKNOWN_PREFIX | 2    | 5",
        "SELECT * { ?s ?p ?o } SELECT * {}     | SYNTAX         | 1    | 23",
        "define get:soft \"x\" SELECT * {}     | SYNTAX         | 1    | 7",
        "SELECT * { ?s ?p <<( ?a ?b ?c )>> }   | SYNTAX         | 1    | 18",
        "SELECT * { ?s ?p \"open }             | SYNTAX         | 1    | 25",
        "SELECT * { ?s ?p ?o                   | SYNTAX         | 1    | 18",
        "SELECT (?s AS ?s) { ?s ?p ?o }        | SYNTAX         |      | "
      })
  void tellsWhereAnErrorIs(String query, Reason reason, Integer line, Integer column) {
    InvalidQueryException refused = refused(query.replace("~", "\n"));

    assertThat(refused.reason()).isEqualTo(reason);
    if (line != null) {
      assertThat(refused.line()).hasValue(line);
      assertThat(refused.column()).hasValue(column);
    }
    refused.line().ifPresent(known -> assertThat(known).isPositive());
    assertThat(refused.getMessage()).doesNotContain("?s").doesNotContain("foaf");
  }

  @ParameterizedTest
  @DisplayName("AC-4.1: a text without a query is no update")
  @ValueSource(strings = {"", "  ", "# nothing", "PREFIX a: <b:>", "BASE <http://x/>"})
  void refusesNothing(String query) {
    InvalidQueryException refused = refused(query);
    assertThat(refused.reason()).isEqualTo(Reason.SYNTAX);
    refused.line().ifPresent(line -> assertThat(line).isPositive());
  }

  @ParameterizedTest
  @DisplayName("AC-4.2: an update is refused as an update")
  @ValueSource(
      strings = {
        "INSERT DATA { <a:a> <a:b> <a:c> }",
        "PREFIX a: <b:> BASE <http://x/> prefix c: <d:> DELETE WHERE { ?s ?p ?o }",
        "WITH <http://g/> DELETE { ?s ?p ?o } WHERE { ?s ?p ?o }",
        "LOAD <http://x/>",
        "clear all",
        "DROP ALL",
        "CREATE GRAPH <http://x/>",
        "ADD DEFAULT TO <http://x/>",
        "MOVE DEFAULT TO <http://x/>",
        "COPY DEFAULT TO <http://x/>"
      })
  void refusesUpdates(String update) {
    assertThat(refused(update).reason()).isEqualTo(Reason.UPDATE);
  }

  @Test
  @DisplayName("AC-5.3: a query that is too long is refused")
  void refusesWhatIsTooLong() {
    String query = "SELECT * { ?s ?p ?o } #";
    int room = QueryCheck.MAX_LENGTH - query.length();

    assertThat(check.check(query + "x".repeat(room)).form()).isEqualTo(QueryForm.SELECT);
    assertThat(refused(query + "x".repeat(room + 1)).reason()).isEqualTo(Reason.TOO_LONG);
  }

  @Test
  @DisplayName("AC-5.3: a query that is nested too deeply is refused")
  void refusesWhatIsTooDeep() {
    String deepest =
        "SELECT * " + "{".repeat(QueryCheck.MAX_DEPTH) + "}".repeat(QueryCheck.MAX_DEPTH);
    assertThat(check.check(deepest).form()).isEqualTo(QueryForm.SELECT);
    for (int depth : new int[] {QueryCheck.MAX_DEPTH + 1, 3_000, 40_000}) {
      assertThat(
              refused("SELECT * { FILTER(" + "(".repeat(depth) + "1" + ")".repeat(depth) + ") }"))
          .extracting(InvalidQueryException::reason)
          .isEqualTo(Reason.TOO_DEEP);
      assertThat(refused("SELECT * " + "{".repeat(depth) + "}".repeat(depth)).reason())
          .isEqualTo(Reason.TOO_DEEP);
    }
    // As long as it may be, but not deep
    assertThat(check.check("SELECT * { " + "{} UNION ".repeat(10_000) + "{} }").form())
        .isEqualTo(QueryForm.SELECT);
  }

  @ParameterizedTest
  @DisplayName("AC-1.5: a query that declares its prefixes is not changed")
  @ValueSource(
      strings = {
        "SELECT * { ?s ?p ?o }",
        "PREFIX skos: <urn:own:>\nSELECT * { ?s skos:prefLabel ?o }",
        "prefix : <urn:own:> SELECT * { ?s :a ?o . ?s ?p 'skos:x' } # ex:y"
      })
  void leavesQueriesAlone(String query) {
    assertThat(check.check(query).text()).isEqualTo(query);
  }

  @ParameterizedTest
  @DisplayName("AC-1.4: missing declarations come right before the query itself")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "SELECT * { ?s skos:a ?o } | $SELECT * { ?s skos:a ?o }",
        "# SELECT~select * { ?s skos:a ?o } | # SELECT~$select * { ?s skos:a ?o }",
        "BASE <http://x/> SELECT * { ?s skos:a ?o } | BASE <http://x/> $SELECT * { ?s skos:a ?o }",
        "BASE <http://x/^> \t#^~ ASK { ?s skos:a 1 } | BASE <http://x/^> \t#^~ $ASK { ?s skos:a 1 }",
        "PREFIX a: <a:> BASE <http://\\u00e9/> DESCRIBE skos:a a:b"
            + " | PREFIX a: <a:> BASE <http://\\u00e9/> $DESCRIBE skos:a a:b",
        "# \\u000aBASE <http://x/>~CONSTRUCT { ?s skos:a ?o } { ?s a ?o }"
            + " | # \\u000aBASE <http://x/>~$CONSTRUCT { ?s skos:a ?o } { ?s a ?o }"
      })
  void addsDeclarations(String query, String expected) {
    for (String newline : new String[] {"\n", "\r", "\r\n"}) {
      String sent = query.replace("~", newline).replace("^", "\ud83d\ude00");
      CheckedQuery checked = check.check(sent);
      assertThat(checked.text())
          .isEqualTo(
              expected
                  .replace("~", newline)
                  .replace("^", "\ud83d\ude00")
                  .replace("$", "PREFIX skos: <" + SKOS + "> "));
      // It means the same for a store that knows no prefixes, and stands on the same lines
      Query original = new Query();
      original.setPrefix("skos", SKOS);
      QueryFactory.parse(original, sent, null, Syntax.syntaxSPARQL_11);
      Query added = QueryFactory.create(checked.text(), Syntax.syntaxSPARQL_11);
      assertThat(added.getQueryPattern()).isEqualTo(original.getQueryPattern());
    }
  }

  @Test
  @DisplayName("AC-1.4: only what is missing is added, also the empty prefix")
  void addsOnlyWhatIsMissing() {
    CheckedQuery checked =
        check.check("PREFIX skos: <urn:own:> SELECT * { ?s skos:a :b ; ex:c 'ex:d'^^ex:e }");

    assertThat(checked.text())
        .isEqualTo(
            "PREFIX skos: <urn:own:> PREFIX : <urn:none:> PREFIX ex: <"
                + EX
                + "> SELECT * { ?s skos:a :b ; ex:c 'ex:d'^^ex:e }");
    assertThat(checked.prefixes())
        .containsOnly(
            Map.entry("skos", "urn:own:"), Map.entry("", "urn:none:"), Map.entry("ex", EX));
  }

  private InvalidQueryException refused(String query) {
    InvalidQueryException refused =
        catchThrowableOfType(InvalidQueryException.class, () -> check.check(query));
    assertThat(refused).isNotNull();
    return refused;
  }
}
