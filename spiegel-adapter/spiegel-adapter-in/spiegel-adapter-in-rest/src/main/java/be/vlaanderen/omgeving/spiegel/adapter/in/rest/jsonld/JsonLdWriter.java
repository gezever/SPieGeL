package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContext.Term;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shared.JenaException;
import org.apache.jena.vocabulary.RDF;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes descriptions as JSON-LD, in one shape for all of them (FR-2 and FR-3 of feature 003): the
 * resource first, as a tree, and then what is left. For a page of a list, the list comes before the
 * resource. The names come from the context of a tenant.
 *
 * <p>It does not use a JSON-LD library, because framing with one is slow and leaves out other
 * subjects (ADR 0017). It can be used by several requests at the same time.
 */
@Slf4j
public final class JsonLdWriter {

  /** Below this number of nested objects, there is only an {@code id}. */
  private static final int MAX_DEPTH = 10;

  /**
   * The number of characters in the values of nodes that are written more than once, from which
   * that stops. The number of triples says little about the size when a node has a long text. It is
   * the same on every node, whatever its memory, so that they all give the same document.
   */
  private static final long MAX_REPEATED_TEXT = 4L * 1024 * 1024;

  private static final JsonMapper JSON = JsonMapper.shared();

  /** Other values keep their order, before the links. */
  private static final Comparator<Node> LINKS_BY_IRI =
      Comparator.comparing(node -> node.isURI() ? node.getURI() : "");

  private final JsonLdContext context;
  private final String contextUrl;
  private final Set<String> warned = ConcurrentHashMap.newKeySet();

  /**
   * Creates a writer for a tenant with a context.
   *
   * @param context the context in use
   * @param contextUrl where clients find it
   */
  public JsonLdWriter(JsonLdContext context, String contextUrl) {
    this.context = context;
    this.contextUrl = contextUrl;
  }

  /**
   * Creates a writer for a tenant without a context. Every document then holds the prefixes of the
   * description, and has no short names.
   */
  public JsonLdWriter() {
    this(null, null);
  }

  /**
   * Writes a description in which any resource can be nested.
   *
   * @see #write(Graph, List, String, int)
   */
  public byte[] write(Graph description, List<String> first, int maxRepeated) {
    return write(description, first, null, maxRepeated);
  }

  /**
   * Writes a description.
   *
   * @param description the description, which nobody may change meanwhile
   * @param first the URIs of what comes first, in this order: the resource that it describes, or a
   *     list and its resource. In other places they have only an {@code id}, and their links are
   *     ordered by IRI
   * @param apart how the URIs begin of resources that are never nested, such as the terms of a
   *     vocabulary, or {@code null} if there are none. They have an object of their own, and in
   *     other places only an {@code id}
   * @param maxRepeated the number of triples from which nodes are no longer written more than once.
   *     Long text can end that sooner
   * @return the document, in UTF-8
   * @throws JenaException if JSON-LD cannot express the description
   */
  public byte[] write(Graph description, List<String> first, String apart, int maxRepeated) {
    return new Document(description, first, apart, maxRepeated, false).write();
  }

  /**
   * Writes a description as JSON: the same document, but without the URL of the context. The
   * response has to refer to {@link #contextUrl()} then.
   *
   * @see #write(Graph, List, String, int)
   */
  public byte[] writeJson(Graph description, List<String> first, String apart, int maxRepeated) {
    return new Document(description, first, apart, maxRepeated, true).write();
  }

  /** Where clients find the context, or {@code null} if there is none. */
  public String contextUrl() {
    return contextUrl;
  }

  /** One document that is being written. */
  private final class Document {

    private static final Node TYPE = RDF.type.asNode();

    private final Graph graph;
    private final Set<Node> first;
    private final String apart;
    private final int maxRepeated;
    private final boolean contextIsLinked;
    private final JsonLdContext names;
    private final PrefixedNames prefixedNames;
    private final RdfLists lists;

    /** The blank nodes that need an {@code id}, because the document has them in two places. */
    private final Set<Node> identified = new HashSet<>();

    private final Map<Node, String> labels = new HashMap<>();

    private JsonGenerator json;
    private final Map<Node, Integer> written = new HashMap<>();
    private final Deque<Node> path = new ArrayDeque<>();
    private final Queue<Node> cutOff = new ArrayDeque<>();
    private int repeated;
    private long repeatedText;

    Document(
        Graph graph, List<String> first, String apart, int maxRepeated, boolean contextIsLinked) {
      this.graph = graph;
      this.first = new LinkedHashSet<>();
      first.forEach(uri -> this.first.add(NodeFactory.createURI(uri)));
      this.apart = apart;
      this.maxRepeated = maxRepeated;
      this.contextIsLinked = contextIsLinked;
      names =
          context != null
              ? context
              : JsonLdContext.ofPrefixes(graph.getPrefixMapping().getNsPrefixMap());
      prefixedNames = new PrefixedNames(names.prefixes(), graph);
      lists = new RdfLists(graph);
    }

    byte[] write() {
      // Only when all has been written is it known which blank nodes appear twice. So it is written
      // twice, the first time to nowhere
      if (graph.stream().anyMatch(triple -> triple.getSubject().isBlank())) {
        write(OutputStream.nullOutputStream());
        written.forEach(
            (node, times) -> {
              if (node.isBlank() && times > 1) {
                identified.add(node);
              }
            });
      }
      ByteArrayOutputStream body = new ByteArrayOutputStream();
      write(body);
      return body.toByteArray();
    }

    private void write(OutputStream output) {
      written.clear();
      labels.clear();
      repeated = 0;
      repeatedText = 0;
      try (JsonGenerator generator = JSON.createGenerator(output)) {
        json = generator;
        json.writeStartObject();
        writeContext();
        json.writeArrayPropertyStart("@graph");
        writeObjects();
        json.writeEndArray();
        json.writeEndObject();
      }
    }

    private void writeContext() {
      Set<String> switchedOff = prefixedNames.switchedOff();
      if (context == null) {
        json.writeName("@context");
        writeOwnContext(switchedOff);
      } else if (switchedOff.isEmpty()) {
        if (!contextIsLinked) {
          json.writeStringProperty("@context", contextUrl);
        }
      } else if (contextIsLinked) {
        json.writeName("@context");
        writeSwitchedOff(switchedOff);
      } else {
        json.writeArrayPropertyStart("@context");
        json.writeString(contextUrl);
        writeSwitchedOff(switchedOff);
        json.writeEndArray();
      }
    }

    private void writeSwitchedOff(Set<String> prefixes) {
      json.writeStartObject();
      prefixes.forEach(json::writeNullProperty);
      json.writeEndObject();
    }

    private void writeOwnContext(Set<String> switchedOff) {
      json.writeStartObject();
      json.writeStringProperty("id", "@id");
      json.writeObjectPropertyStart("type");
      json.writeStringProperty("@id", "@type");
      json.writeStringProperty("@container", "@set");
      json.writeEndObject();
      new TreeMap<>(names.prefixes())
          .forEach(
              (prefix, iri) -> {
                if (!switchedOff.contains(prefix)) {
                  json.writeObjectPropertyStart(prefix);
                  json.writeStringProperty("@id", iri);
                  // JSON-LD does not take every IRI for a prefix by itself
                  json.writeBooleanProperty("@prefix", true);
                  json.writeEndObject();
                }
              });
      json.writeEndObject();
    }

    /** What comes first, then every subject that is not nested in it, so that nothing is lost. */
    private void writeObjects() {
      first.forEach(node -> writeInFull(node, 0));
      List<Node> resources = new ArrayList<>();
      List<Node> blankNodes = new ArrayList<>();
      Set<Node> subjects = new LinkedHashSet<>();
      graph.find().forEachRemaining(triple -> subjects.add(triple.getSubject()));
      for (Node subject : subjects) {
        if (!written.containsKey(subject) && !lists.isCell(subject)) {
          (subject.isBlank() ? blankNodes : resources).add(subject);
        }
      }
      resources.sort(Comparator.comparing(Node::getURI));
      for (Node other : resources) {
        if (!written.containsKey(other) || !lists.isIn(other)) {
          writeInFull(other, 0);
        }
      }
      writeCutOff();
      // First those to which nothing refers, because the others are probably nested in them
      for (Node other : blankNodes) {
        if (!graph.contains(Node.ANY, Node.ANY, other)) {
          writeInFull(other, 0);
          writeCutOff();
        }
      }
      for (Node other : blankNodes) {
        if (!written.containsKey(other)) {
          writeInFull(other, 0);
          writeCutOff();
        }
      }
    }

    /** Writes the blank nodes of which there is only an {@code id} so far, in that order. */
    private void writeCutOff() {
      while (!cutOff.isEmpty()) {
        Node node = cutOff.remove();
        if (!written.containsKey(node)) {
          writeInFull(node, 0);
        }
      }
    }

    /** Writes a node to which another refers. */
    private void writeReference(Node node, int depth) {
      boolean described = graph.contains(node, Node.ANY, Node.ANY);
      if (described && !mustBeCut(node, depth)) {
        writeInFull(node, depth);
        return;
      }
      if (node.isBlank()) {
        identified.add(node);
        if (described) {
          cutOff.add(node);
        }
      }
      json.writeStartObject();
      json.writeStringProperty("id", id(node));
      json.writeEndObject();
    }

    private boolean mustBeCut(Node node, int depth) {
      return first.contains(node)
          || (apart != null && node.isURI() && node.getURI().startsWith(apart))
          || path.contains(node)
          || depth > MAX_DEPTH
          || (written.containsKey(node) && (lists.isIn(node) || isRepeatedEnough()));
    }

    private boolean isRepeatedEnough() {
      return repeated > maxRepeated || repeatedText > MAX_REPEATED_TEXT;
    }

    private void writeInFull(Node node, int depth) {
      Map<Node, List<Node>> values = new LinkedHashMap<>();
      int size = 0;
      long text = 0;
      for (Triple triple : graph.find(node, Node.ANY, Node.ANY).toList()) {
        values
            .computeIfAbsent(triple.getPredicate(), any -> new ArrayList<>())
            .add(triple.getObject());
        size++;
        text += length(triple.getObject());
      }
      if (written.merge(node, 1, Integer::sum) > 1) {
        repeated += size;
        repeatedText += text;
      }
      if (first.contains(node)) {
        values.values().forEach(objects -> objects.sort(LINKS_BY_IRI));
      }
      path.push(node);
      json.writeStartObject();
      if (node.isURI() || identified.contains(node)) {
        json.writeStringProperty("id", id(node));
      }
      writeTypes(values);
      values.forEach((predicate, objects) -> writeProperty(predicate.getURI(), objects, depth));
      json.writeEndObject();
      path.pop();
    }

    /** Writes the classes, and takes them out of the values. A literal is no class. */
    private void writeTypes(Map<Node, List<Node>> values) {
      List<Node> types = values.remove(TYPE);
      if (types == null) {
        return;
      }
      List<Node> literals = types.stream().filter(type -> !isResource(type)).toList();
      if (!literals.isEmpty()) {
        values.put(TYPE, literals);
      }
      if (literals.size() == types.size()) {
        return;
      }
      json.writeArrayPropertyStart("type");
      for (Node type : types) {
        if (type.isBlank()) {
          identified.add(type);
          json.writeString(id(type));
        } else if (type.isURI()) {
          json.writeString(typeName(type.getURI()));
        }
      }
      json.writeEndArray();
    }

    /** Divides the values over the terms for their kinds, and the name for all other values. */
    private void writeProperty(String predicate, List<Node> values, int depth) {
      Map<Term, List<Node>> byTerm = new LinkedHashMap<>();
      List<Node> others = new ArrayList<>();
      for (Node value : values) {
        Term term = term(predicate, value);
        (term == null ? others : byTerm.computeIfAbsent(term, any -> new ArrayList<>())).add(value);
      }
      byTerm.forEach(
          (term, ofTerm) -> {
            json.writeName(term.name());
            if (names.term(predicate, ValueKind.LANGUAGE) == term) {
              writeLanguages(term, ofTerm);
            } else {
              writeArray(term, ofTerm, value -> writeValue(value, true, depth));
            }
          });
      if (!others.isEmpty()) {
        json.writeArrayPropertyStart(prefixedNames.of(predicate));
        others.forEach(value -> writeValue(value, false, depth));
        json.writeEndArray();
      }
    }

    private Term term(String predicate, Node value) {
      if (isResource(value)) {
        return lists.members(value) == null ? names.term(predicate, ValueKind.LINK) : null;
      }
      if (!value.isLiteral() || value.getLiteralBaseDirection() != null) {
        return null;
      }
      if (!value.getLiteralLanguage().isEmpty()) {
        return names.term(predicate, ValueKind.LANGUAGE);
      }
      ValueKind kind = ValueKind.datatype(value.getLiteralDatatypeURI());
      Term term = names.term(predicate, kind);
      return term == null && kind.equals(ValueKind.TEXT)
          ? names.term(predicate, ValueKind.LANGUAGE)
          : term;
    }

    private void writeLanguages(Term term, List<Node> values) {
      Map<String, List<Node>> byLanguage = new TreeMap<>();
      for (Node value : values) {
        String language = value.getLiteralLanguage();
        byLanguage
            .computeIfAbsent(language.isEmpty() ? "@none" : language, any -> new ArrayList<>())
            .add(value);
      }
      json.writeStartObject();
      byLanguage.forEach(
          (language, texts) -> {
            json.writeName(language);
            writeArray(term, texts, text -> json.writeString(text.getLiteralLexicalForm()));
          });
      json.writeEndObject();
    }

    /** Writes an array, or one value by itself if the term is meant for that. */
    private void writeArray(Term term, Collection<Node> values, Consumer<Node> writer) {
      boolean array = term.set() || values.size() > 1;
      if (array) {
        json.writeStartArray();
      }
      values.forEach(writer);
      if (array) {
        json.writeEndArray();
      }
      if (array && !term.set() && warned.add(term.name())) {
        log.warn(
            "The term '{}' of {} stands for one value, but a description has several values, so"
                + " that it is an array there. The next major version needs the container @set",
            term.name(),
            contextUrl);
      }
    }

    /**
     * @param hasTerm whether the name of the property already tells the datatype
     */
    private void writeValue(Node value, boolean hasTerm, int depth) {
      List<Node> members = lists.members(value);
      if (members != null) {
        json.writeStartObject();
        json.writeArrayPropertyStart("@list");
        members.forEach(member -> writeValue(member, false, depth + 1));
        json.writeEndArray();
        json.writeEndObject();
      } else if (isResource(value)) {
        writeReference(value, depth + 1);
      } else if (!value.isLiteral()) {
        throw new JenaException("JSON-LD cannot express a triple term");
      } else if (hasTerm || value.getLiteralDatatypeURI().equals(ValueKind.TEXT.name())) {
        json.writeString(value.getLiteralLexicalForm());
      } else {
        writeLiteral(value);
      }
    }

    private void writeLiteral(Node value) {
      json.writeStartObject();
      json.writeStringProperty("@value", value.getLiteralLexicalForm());
      if (value.getLiteralLanguage().isEmpty()) {
        json.writeStringProperty("@type", typeName(value.getLiteralDatatypeURI()));
      } else {
        json.writeStringProperty("@language", value.getLiteralLanguage());
        if (value.getLiteralBaseDirection() != null) {
          json.writeStringProperty("@direction", value.getLiteralBaseDirection().direction());
        }
      }
      json.writeEndObject();
    }

    private static int length(Node value) {
      if (value.isLiteral()) {
        return value.getLiteralLexicalForm().length();
      }
      return value.isURI() ? value.getURI().length() : 0;
    }

    private static boolean isResource(Node node) {
      return node.isURI() || node.isBlank();
    }

    /** The name of a class or a datatype. */
    private String typeName(String iri) {
      String name = names.names().get(iri);
      return name == null ? prefixedNames.of(iri) : name;
    }

    private String id(Node node) {
      return node.isURI()
          ? node.getURI()
          : labels.computeIfAbsent(node, any -> "_:b" + labels.size());
    }
  }
}
