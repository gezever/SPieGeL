package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.model.QueryResult;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Rows;
import be.vlaanderen.omgeving.spiegel.model.QueryResult.Truth;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ARQ;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.riot.rowset.RowSetWriterRegistry;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingBuilder;
import org.apache.jena.sparql.exec.RowSetStream;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.vocabulary.XSD;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes tables and truth values in the formats of SPARQL 1.1.
 *
 * <p>JSON and XML do not come from Jena: its writers have no place for {@code link}, which says
 * that a result is incomplete, and it writes characters in XML that no parser accepts.
 */
final class ResultWriter {

  private static final String NAMESPACE = "http://www.w3.org/2005/sparql-results#";
  private static final JsonMapper JSON = JsonMapper.shared();
  private static final XMLOutputFactory XML = XMLOutputFactory.newFactory();

  static {
    JenaSystem.init();
    RowSetWriterRegistry.init();
  }

  private ResultWriter() {}

  /** The result in a format, or {@code null} if that format cannot express it. */
  static byte[] write(QueryResult result, ResultFormat format) {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    switch (format) {
      case JSON -> new Json(body).write(result);
      case XML -> {
        try {
          new Xml(body).write(result);
        } catch (NoXmlException e) {
          return null;
        } catch (XMLStreamException e) {
          throw new IllegalStateException(e); // there is no stream that can fail
        }
      }
      case CSV -> writeWithJena((Rows) result, ResultSetLang.RS_CSV, body);
      case TSV -> writeWithJena((Rows) result, ResultSetLang.RS_TSV, body);
    }
    return body.toByteArray();
  }

  private static void writeWithJena(Rows result, Lang language, ByteArrayOutputStream body) {
    List<Var> variables = result.variables().stream().map(Var::alloc).toList();
    Iterator<Binding> rows = result.rows().stream().map(row -> binding(variables, row)).iterator();
    RowSetWriterRegistry.getFactory(language)
        .create(language)
        .write(body, RowSetStream.create(variables, rows), ARQ.getContext());
  }

  private static Binding binding(List<Var> variables, List<Node> row) {
    BindingBuilder binding = Binding.builder();
    for (int i = 0; i < row.size(); i++) {
      if (row.get(i) != null) {
        binding.add(variables.get(i), row.get(i));
      }
    }
    return binding.build();
  }

  /** The datatype of a literal as a result names it, or {@code null} for plain text. */
  private static String datatype(Node literal) {
    String datatype = literal.getLiteralDatatypeURI();
    return XSD.xstring.getURI().equals(datatype) ? null : datatype;
  }

  /** Gives blank nodes the names {@code b0}, {@code b1} and so on, because their own are long. */
  private static final class Labels {

    private final Map<Node, String> labels = new HashMap<>();

    String of(Node node) {
      return labels.computeIfAbsent(node, any -> "b" + labels.size());
    }
  }

  private static final class Json {

    private final Labels labels = new Labels();
    private final JsonGenerator json;

    Json(ByteArrayOutputStream body) {
      json = JSON.createGenerator(body);
    }

    void write(QueryResult result) {
      json.writeStartObject();
      json.writeObjectPropertyStart("head");
      if (result instanceof Rows rows) {
        json.writeArrayPropertyStart("vars");
        rows.variables().forEach(json::writeString);
        json.writeEndArray();
      }
      if (!result.complete()) {
        json.writeArrayPropertyStart("link");
        json.writeString(QueryResult.INCOMPLETE);
        json.writeEndArray();
      }
      json.writeEndObject();
      switch (result) {
        case Truth truth -> json.writeBooleanProperty("boolean", truth.value());
        case Rows rows -> writeRows(rows);
        case QueryResult.Triples triples -> throw new IllegalArgumentException("A graph");
      }
      json.writeEndObject();
      json.close();
    }

    private void writeRows(Rows result) {
      json.writeObjectPropertyStart("results");
      json.writeArrayPropertyStart("bindings");
      for (List<Node> row : result.rows()) {
        json.writeStartObject();
        for (int i = 0; i < row.size(); i++) {
          if (row.get(i) != null) {
            json.writeName(result.variables().get(i));
            writeValue(row.get(i));
          }
        }
        json.writeEndObject();
      }
      json.writeEndArray();
      json.writeEndObject();
    }

    private void writeValue(Node node) {
      json.writeStartObject();
      if (node.isURI()) {
        json.writeStringProperty("type", "uri");
        json.writeStringProperty("value", text(node.getURI()));
      } else if (node.isBlank()) {
        json.writeStringProperty("type", "bnode");
        json.writeStringProperty("value", labels.of(node));
      } else if (node.isTripleTerm()) {
        Triple triple = node.getTriple();
        json.writeStringProperty("type", "triple");
        json.writeObjectPropertyStart("value");
        json.writeName("subject");
        writeValue(triple.getSubject());
        json.writeName("predicate");
        writeValue(triple.getPredicate());
        json.writeName("object");
        writeValue(triple.getObject());
        json.writeEndObject();
      } else {
        json.writeStringProperty("type", "literal");
        json.writeStringProperty("value", text(node.getLiteralLexicalForm()));
        if (!node.getLiteralLanguage().isEmpty()) {
          json.writeStringProperty("xml:lang", node.getLiteralLanguage());
        } else if (datatype(node) != null) {
          json.writeStringProperty("datatype", datatype(node));
        }
      }
      json.writeEndObject();
    }

    /** The text with a question mark for each half of a character, which UTF-8 does not have. */
    private static String text(String text) {
      return text.codePoints().anyMatch(c -> c >= Character.MIN_SURROGATE && c <= 0xDFFF)
          ? new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)
          : text;
    }
  }

  /** Says that a text has a character that XML does not have. */
  private static final class NoXmlException extends RuntimeException {

    NoXmlException() {
      super(null, null, false, false);
    }
  }

  private static final class Xml {

    private final Labels labels = new Labels();
    private final XMLStreamWriter xml;

    Xml(ByteArrayOutputStream body) throws XMLStreamException {
      xml = XML.createXMLStreamWriter(body, StandardCharsets.UTF_8.name());
    }

    void write(QueryResult result) throws XMLStreamException {
      xml.writeStartDocument(StandardCharsets.UTF_8.name(), "1.0");
      xml.writeStartElement("sparql");
      xml.writeDefaultNamespace(NAMESPACE);
      xml.writeStartElement("head");
      if (result instanceof Rows rows) {
        for (String variable : rows.variables()) {
          xml.writeEmptyElement("variable");
          writeAttribute("name", variable);
        }
      }
      if (!result.complete()) {
        xml.writeEmptyElement("link");
        writeAttribute("href", QueryResult.INCOMPLETE);
      }
      xml.writeEndElement();
      switch (result) {
        case Truth truth -> writeElement("boolean", String.valueOf(truth.value()));
        case Rows rows -> writeRows(rows);
        case QueryResult.Triples triples -> throw new IllegalArgumentException("A graph");
      }
      xml.writeEndDocument();
      xml.close();
    }

    private void writeRows(Rows result) throws XMLStreamException {
      xml.writeStartElement("results");
      for (List<Node> row : result.rows()) {
        xml.writeStartElement("result");
        for (int i = 0; i < row.size(); i++) {
          if (row.get(i) != null) {
            xml.writeStartElement("binding");
            writeAttribute("name", result.variables().get(i));
            writeValue(row.get(i));
            xml.writeEndElement();
          }
        }
        xml.writeEndElement();
      }
      xml.writeEndElement();
    }

    private void writeValue(Node node) throws XMLStreamException {
      if (node.isURI()) {
        writeElement("uri", node.getURI());
      } else if (node.isBlank()) {
        writeElement("bnode", labels.of(node));
      } else if (node.isTripleTerm()) {
        Triple triple = node.getTriple();
        xml.writeStartElement("triple");
        writePart("subject", triple.getSubject());
        writePart("predicate", triple.getPredicate());
        writePart("object", triple.getObject());
        xml.writeEndElement();
      } else {
        xml.writeStartElement("literal");
        if (!node.getLiteralLanguage().isEmpty()) {
          xml.writeAttribute(
              "xml", "http://www.w3.org/XML/1998/namespace", "lang", node.getLiteralLanguage());
        } else if (datatype(node) != null) {
          writeAttribute("datatype", datatype(node));
        }
        writeText(node.getLiteralLexicalForm());
        xml.writeEndElement();
      }
    }

    private void writePart(String name, Node node) throws XMLStreamException {
      xml.writeStartElement(name);
      writeValue(node);
      xml.writeEndElement();
    }

    private void writeElement(String name, String text) throws XMLStreamException {
      xml.writeStartElement(name);
      writeText(text);
      xml.writeEndElement();
    }

    private void writeAttribute(String name, String text) throws XMLStreamException {
      // A parser makes a space of a tab or the end of a line in an attribute
      if (text.chars().anyMatch(c -> c < ' ')) {
        throw new NoXmlException();
      }
      check(text);
      xml.writeAttribute(name, text);
    }

    private void writeText(String text) throws XMLStreamException {
      check(text);
      int start = 0;
      for (int end = text.indexOf('\r'); end >= 0; end = text.indexOf('\r', start)) {
        xml.writeCharacters(text.substring(start, end));
        // A parser makes a line feed of it otherwise
        xml.writeEntityRef("#13");
        start = end + 1;
      }
      xml.writeCharacters(text.substring(start));
    }

    /** Lets only the characters of XML 1.0 through. */
    private static void check(String text) {
      if (!text.codePoints()
          .allMatch(
              c ->
                  c == '\t'
                      || c == '\n'
                      || c == '\r'
                      || c >= 0x20 && c <= 0xD7FF
                      || c >= 0xE000 && c <= 0xFFFD
                      || c >= 0x10000)) {
        throw new NoXmlException();
      }
    }
  }
}
