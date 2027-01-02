package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ResultSet;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.ResultSetMgr;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;

/**
 * Reads the version of a tenant's data from a SPARQL endpoint (ADR 0033).
 *
 * <p>It does not take a place in the pool of the data source, so that descriptions which wait there
 * do not hold it up. It asks with the account of the public level, because the version is the same
 * for every level.
 */
public class DataVersionReader {

  private static final String ACCEPT =
      "application/sparql-results+json, application/sparql-results+xml;q=0.8";

  /** Far more than one value needs. */
  private static final int MAX_BYTES = 64 * 1024;

  static {
    ResultSetLang.init();
  }

  private final SparqlClient client;
  private final String purpose;
  private final String query;

  /**
   * @param dataSource where to read
   * @param tenant the name of the tenant, for the log
   * @param query the {@code SELECT} query, which is sent as it is
   */
  public DataVersionReader(SparqlEndpointConfiguration dataSource, String tenant, String query) {
    this.client = new SparqlClient(dataSource, AccessLevel.PUBLIC);
    this.purpose = "the data version of tenant '" + tenant + "'";
    this.query = query;
  }

  /**
   * Reads the version as it is now.
   *
   * @return the text of the only value in the answer
   * @throws SourceFailedException if the data source fails, or answers with anything but one value
   */
  public String read() {
    String[] version = new String[1];
    client.run(
        purpose, query, ACCEPT, (headers, body) -> version[0] = read(headers.contentType(), body));
    return version[0];
  }

  private String read(String contentType, InputStream body) throws IOException {
    Lang language = RDFLanguages.contentTypeToLang(contentType.split(";", 2)[0].strip());
    if (!ResultSetLang.RS_JSON.equals(language) && !ResultSetLang.RS_XML.equals(language)) {
      throw client.failed(purpose, "a content type that cannot be used");
    }
    byte[] answer = body.readNBytes(MAX_BYTES + 1);
    if (answer.length > MAX_BYTES) {
      throw client.failed(purpose, "an answer that is too long");
    }
    ResultSet rows = ResultSetMgr.read(new ByteArrayInputStream(answer), language);
    if (!rows.hasNext()) {
      throw client.failed(purpose, "no row");
    }
    Binding row = rows.nextBinding();
    if (rows.hasNext()) {
      throw client.failed(purpose, "more than one row");
    }
    Iterator<Var> variables = row.vars();
    Node value = variables.hasNext() ? row.get(variables.next()) : null;
    if (value == null || variables.hasNext()) {
      throw client.failed(purpose, "a row without exactly one value");
    }
    if (value.isLiteral()) {
      return value.getLiteralLexicalForm();
    }
    if (value.isURI()) {
      return value.getURI();
    }
    throw client.failed(purpose, "a value that is neither a literal nor an IRI");
  }
}
