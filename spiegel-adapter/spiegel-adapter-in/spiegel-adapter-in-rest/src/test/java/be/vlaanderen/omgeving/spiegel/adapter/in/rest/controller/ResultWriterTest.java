package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Rows;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Truth;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ARQ;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.riot.rowset.RowSetReaderRegistry;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.exec.QueryExecResult;
import org.apache.jena.sparql.exec.RowSet;
import org.apache.jena.sys.JenaSystem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResultWriterTest {

  static {
    JenaSystem.init();
    RowSetReaderRegistry.init();
  }

  private static final List<String> TEXTS =
      List.of(
          "",
          " ",
          "a",
          "é",
          "\ud83d\ude00",
          "<&>\"'",
          "]]>",
          "\n",
          "\r",
          "\r\n",
          "\t",
          "a,b",
          "\\",
          "\u0085",
          "\u2028",
          "?x",
          "<!--",
          "  b  ",
          "\u007f",
          "\ufffd");

  @Test
  @DisplayName("AC-1.2, AC-2.1 random tables are the same after writing and reading")
  void keepsRandomTables() {
    for (int seed = 0; seed < 300; seed++) {
      Random random = new Random(seed);
      Rows rows = table(random);
      String about = "seed " + seed;
      assertSame(about, rows, read(rows, ResultFormat.JSON, ResultSetLang.RS_JSON));
      assertSame(about, rows, read(rows, ResultFormat.XML, ResultSetLang.RS_XML));
      assertSame(about, rows, read(rows, ResultFormat.TSV, ResultSetLang.RS_TSV));
      assertThat(read(rows, ResultFormat.CSV, ResultSetLang.RS_CSV).rows())
          .as(about)
          .hasSameSizeAs(rows.rows());
    }
  }

  @Test
  @DisplayName("AC-2.1 what the formats look like")
  void writesFormats() {
    Rows rows =
        new Rows(
            List.of("a", "b"),
            List.of(
                Arrays.asList(
                    NodeFactory.createURI("https://example.org/é"),
                    NodeFactory.createLiteralLang("een, \"twee\"", "nl")),
                Arrays.asList(null, NodeFactory.createLiteralDT("1", XSDDatatype.XSDinteger)),
                Arrays.asList(NodeFactory.createBlankNode(), NodeFactory.createLiteralString("x"))),
            true);

    assertThat(text(rows, ResultFormat.JSON))
        .isEqualTo(
            """
            {"head":{"vars":["a","b"]},"results":{"bindings":[\
            {"a":{"type":"uri","value":"https://example.org/é"},\
            "b":{"type":"literal","value":"een, \\"twee\\"","xml:lang":"nl"}},\
            {"b":{"type":"literal","value":"1",\
            "datatype":"http://www.w3.org/2001/XMLSchema#integer"}},\
            {"a":{"type":"bnode","value":"b0"},"b":{"type":"literal","value":"x"}}]}}""");
    assertThat(text(rows, ResultFormat.XML))
        .isEqualTo(
            """
            <?xml version="1.0" encoding="UTF-8"?>\
            <sparql xmlns="http://www.w3.org/2005/sparql-results#">\
            <head><variable name="a"/><variable name="b"/></head><results>\
            <result><binding name="a"><uri>https://example.org/é</uri></binding>\
            <binding name="b"><literal xml:lang="nl">een, "twee"</literal></binding></result>\
            <result><binding name="b">\
            <literal datatype="http://www.w3.org/2001/XMLSchema#integer">1</literal>\
            </binding></result>\
            <result><binding name="a"><bnode>b0</bnode></binding>\
            <binding name="b"><literal>x</literal></binding></result></results></sparql>""");
    assertThat(text(rows, ResultFormat.CSV).lines())
        .startsWith("a,b", "https://example.org/é,\"een, \"\"twee\"\"\"", ",1")
        .hasSize(4);
    assertThat(text(rows, ResultFormat.TSV).lines())
        .startsWith("?a\t?b", "<https://example.org/é>\t\"een, \\\"twee\\\"\"@nl", "\t1")
        .hasSize(4);
  }

  @Test
  @DisplayName("AC-3.1 JSON and XML say that a result is incomplete, and clients can read them")
  void marksIncompleteResults() {
    Rows rows = new Rows(List.of("a"), List.of(), false);

    assertThat(text(rows, ResultFormat.JSON))
        .contains("\"head\":{\"vars\":[\"a\"],\"link\":[\"" + QueryResult.INCOMPLETE + "\"]}");
    assertThat(text(rows, ResultFormat.XML))
        .contains("<variable name=\"a\"/><link href=\"" + QueryResult.INCOMPLETE + "\"/></head>");
    assertThat(read(rows, ResultFormat.JSON, ResultSetLang.RS_JSON).variables())
        .containsExactly("a");
    assertThat(read(rows, ResultFormat.XML, ResultSetLang.RS_XML).variables()).containsExactly("a");
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("AC-2.1 a truth value in JSON and XML")
  void writesTruth(boolean value) {
    Truth truth = new Truth(value);

    assertThat(readAny(truth, ResultFormat.JSON, ResultSetLang.RS_JSON).booleanResult())
        .isEqualTo(value);
    assertThat(readAny(truth, ResultFormat.XML, ResultSetLang.RS_XML).booleanResult())
        .isEqualTo(value);
    assertThat(text(truth, ResultFormat.JSON)).isEqualTo("{\"head\":{},\"boolean\":" + value + "}");
  }

  @ParameterizedTest
  @ValueSource(strings = {"a\u0001b", "\u0000", "\ufffe", "\ud800", "\u001b[0m"})
  @DisplayName("AC-2.8 a character that XML does not have cannot be written")
  void refusesWhatIsNoXml(String text) {
    Rows rows =
        new Rows(List.of("a"), List.of(List.of(NodeFactory.createLiteralString(text))), true);

    assertThat(ResultWriter.write(rows, ResultFormat.XML)).isNull();
    assertThat(ResultWriter.write(rows, ResultFormat.CSV)).isNotEmpty();
    assertThat(read(rows, ResultFormat.JSON, ResultSetLang.RS_JSON).rows().getFirst().getFirst())
        .isEqualTo(NodeFactory.createLiteralString(text.replace('\ud800', '?')));
  }

  @Test
  @DisplayName("AC-1.2 a triple as a value, which some data sources have")
  void writesTriples() {
    Node a = NodeFactory.createURI("urn:a");
    Node triple =
        NodeFactory.createTripleTerm(Triple.create(a, a, NodeFactory.createLiteralString("x")));
    Rows rows = new Rows(List.of("t"), List.of(List.of(triple)), true);

    assertSame("JSON", rows, read(rows, ResultFormat.JSON, ResultSetLang.RS_JSON));
    assertSame("XML", rows, read(rows, ResultFormat.XML, ResultSetLang.RS_XML));
  }

  private static Rows table(Random random) {
    List<String> variables = List.of("a", "b_1", "é").subList(0, 1 + random.nextInt(3));
    List<Node> blankNodes = List.of(NodeFactory.createBlankNode(), NodeFactory.createBlankNode());
    List<List<Node>> rows = new ArrayList<>();
    for (int i = random.nextInt(5); i > 0; i--) {
      rows.add(
          Arrays.asList(
              variables.stream().map(any -> value(random, blankNodes)).toArray(Node[]::new)));
    }
    return new Rows(variables, rows, random.nextBoolean());
  }

  private static Node value(Random random, List<Node> blankNodes) {
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(4); i > 0; i--) {
      text.append(TEXTS.get(random.nextInt(TEXTS.size())));
    }
    return switch (random.nextInt(7)) {
      case 0 -> null;
      case 1 -> blankNodes.get(random.nextInt(2));
      case 2 -> NodeFactory.createURI("https://example.org/é?a=1&b=" + random.nextInt(9));
      case 3 ->
          NodeFactory.createLiteralLang(text.toString(), random.nextBoolean() ? "nl" : "nl-BE");
      case 4 -> NodeFactory.createLiteralDT(text.toString(), XSDDatatype.XSDinteger);
      case 5 ->
          NodeFactory.createLiteralDT(
              text.toString(), TypeMapper.getInstance().getSafeTypeByName("urn:t?a&b"));
      default -> NodeFactory.createLiteralString(text.toString());
    };
  }

  private static String text(QueryResult result, ResultFormat format) {
    return new String(ResultWriter.write(result, format), StandardCharsets.UTF_8);
  }

  private static QueryExecResult readAny(QueryResult result, ResultFormat format, Lang language) {
    return RowSetReaderRegistry.getFactory(language)
        .create(language)
        .readAny(new ByteArrayInputStream(ResultWriter.write(result, format)), ARQ.getContext());
  }

  private static Rows read(Rows written, ResultFormat format, Lang language) {
    RowSet table = readAny(written, format, language).rowSet();
    List<Var> variables = table.getResultVars();
    List<List<Node>> rows = new ArrayList<>();
    while (table.hasNext()) {
      Binding row = table.next();
      rows.add(Arrays.asList(variables.stream().map(row::get).toArray(Node[]::new)));
    }
    return new Rows(variables.stream().map(Var::getVarName).toList(), rows, true);
  }

  /** Blank nodes have other names after reading, but must be the same ones. */
  private static void assertSame(String about, Rows expected, Rows actual) {
    assertThat(actual.variables()).as(about).isEqualTo(expected.variables());
    assertThat(named(actual)).as(about).isEqualTo(named(expected));
  }

  private static List<List<Node>> named(Rows rows) {
    Map<Node, Node> names = new HashMap<>();
    List<List<Node>> named = new ArrayList<>();
    for (List<Node> row : rows.rows()) {
      named.add(
          Arrays.asList(
              row.stream()
                  .map(
                      node ->
                          node == null || !node.isBlank()
                              ? node
                              : names.computeIfAbsent(
                                  node, any -> NodeFactory.createURI("blank:" + names.size())))
                  .toArray(Node[]::new)));
    }
    return named;
  }
}
