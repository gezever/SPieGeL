package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlClient.AnswerHeaders;
import be.vlaanderen.omgeving.spiegel.model.QueryForm;
import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.irix.IRIxResolver;
import org.apache.jena.query.ARQ;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.riot.rowset.RowSetReader;
import org.apache.jena.riot.rowset.RowSetReaderRegistry;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.shared.PrefixMapping;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.exec.QueryExecResult;
import org.apache.jena.sparql.exec.RowSet;
import org.apache.jena.sys.JenaSystem;

/**
 * Reads the answer to a query while it comes in, up to the limits on its number of results and on
 * its size. It fails when the answer breaks off before those.
 */
final class ResultReader {

  /** The highest number of bytes of an answer. In memory it can take four times as much. */
  static final long MAX_BYTES = 20_000_000;

  /** What a store sends has this name, or for some just that of JSON. */
  private static final List<String> TABLES =
      List.of("application/sparql-results+json", "application/json");

  static {
    JenaSystem.init();
    RowSetReaderRegistry.init();
  }

  private final QueryForm form;
  private final Map<String, String> prefixes;
  private final int maxResults;

  /**
   * @param prefixes those of the query, for a graph
   */
  ResultReader(QueryForm form, Map<String, String> prefixes, int maxResults) {
    this.form = form;
    this.prefixes = prefixes;
    this.maxResults = maxResults;
  }

  /** The media types to ask for. */
  String accept() {
    return form.hasGraph() ? SparqlEndpointRepository.ACCEPT : TABLES.getFirst();
  }

  boolean canRead(String contentType) {
    return form.hasGraph()
        ? SparqlEndpointRepository.LANGUAGES.contains(language(contentType))
        : TABLES.contains(mediaType(contentType));
  }

  /**
   * Reads an answer.
   *
   * @param headers with a content type that this can read
   * @throws RuntimeException if the answer is not what the content type says, or breaks off
   */
  QueryResult read(AnswerHeaders headers, InputStream answer) {
    BoundedBody body = new BoundedBody(answer, MAX_BYTES);
    return switch (form) {
      case SELECT -> readRows(body, headers.maxRows());
      case ASK -> new QueryResult.Truth(readTable(body).booleanResult());
      case CONSTRUCT, DESCRIBE -> readGraph(language(headers.contentType()), body);
    };
  }

  private QueryResult readRows(BoundedBody body, int maxOfSource) {
    List<String> variables = List.of();
    List<List<Node>> rows = new ArrayList<>();
    try {
      RowSet table = readTable(body).rowSet();
      // SELECT ?x ?x has one column, but a data source can name it twice
      List<Var> columns = table.getResultVars().stream().distinct().toList();
      variables = columns.stream().map(Var::getVarName).toList();
      while (table.hasNext()) {
        if (rows.size() == maxResults) {
          return new QueryResult.Rows(variables, rows, false);
        }
        Binding row = table.next();
        Node[] values = columns.stream().map(row::get).toArray(Node[]::new);
        rows.add(Collections.unmodifiableList(Arrays.asList(values)));
      }
    } catch (RuntimeException e) {
      // Jena wraps the exception with which the body stops it
      if (!body.isOverflown()) {
        throw e;
      }
      return new QueryResult.Rows(variables, rows, false);
    }
    // At its own limit, nobody but the data source knows whether there was more
    return new QueryResult.Rows(variables, rows, rows.size() < maxOfSource);
  }

  private static QueryExecResult readTable(InputStream body) {
    RowSetReader reader =
        RowSetReaderRegistry.getFactory(ResultSetLang.RS_JSON).create(ResultSetLang.RS_JSON);
    return reader.readAny(body, ARQ.getContext());
  }

  private QueryResult readGraph(Lang language, BoundedBody body) {
    BoundedGraph triples = new BoundedGraph(maxResults);
    try {
      RDFParser.source(body)
          .lang(language)
          // A relative IRI stays so, because where this machine or the data source is, is nobody's
          // business. Without checks, as for a table, because the data is the data source's
          .resolver(IRIxResolver.create().noBase().allowRelative(true).build())
          .checking(false)
          .errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError())
          .parse(triples);
    } catch (RuntimeException e) {
      if (!triples.isOverflown() && !body.isOverflown()) {
        throw e;
      }
    }
    Graph graph = triples.graph();
    PrefixMapping mapping = graph.getPrefixMapping();
    // Those of the data source differ per product
    mapping.clearNsPrefixMap();
    mapping.setNsPrefixes(prefixes);
    return new QueryResult.Triples(graph, !triples.isOverflown() && !body.isOverflown());
  }

  private static Lang language(String contentType) {
    return RDFLanguages.contentTypeToLang(mediaType(contentType));
  }

  private static String mediaType(String contentType) {
    return contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
  }
}
