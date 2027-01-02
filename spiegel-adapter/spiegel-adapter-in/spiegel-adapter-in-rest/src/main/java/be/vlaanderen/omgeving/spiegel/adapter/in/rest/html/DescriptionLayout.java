package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.RdfLists;
import be.vlaanderen.omgeving.spiegel.model.ResourceList;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.SequencedSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/**
 * Divides a description over a page: the resource with its properties, and then a section for
 * everything else that the description says. Every triple gets one place.
 *
 * <p>A blank node is inside the value that holds it. It is written once: where it comes again,
 * there is a reference. One that is too deep gets a section of its own.
 */
final class DescriptionLayout {

  /** The deepest level of nested blank nodes, the same as in JSON-LD. */
  static final int MAX_DEPTH = 10;

  private static final Node TYPE = RDF.type.asNode();
  private static final Pattern NOT_ASCII = Pattern.compile("[^\\x00-\\x7F]+");

  private final SpResource resource;
  private final String terms;
  private final Set<String> continued;
  private final Names names;
  private final ValueOrder order;
  private final BlankNodes blankNodes;
  private final RdfLists lists;

  private final Map<Node, Map<Node, List<Node>>> statements = new LinkedHashMap<>();
  private final Set<Node> objects = new HashSet<>();
  private final Set<Node> predicates = new HashSet<>();
  private final Map<Node, Integer> anchors = new HashMap<>();
  private final Set<String> termAnchors = new HashSet<>();
  private final Set<Node> written = new HashSet<>();
  private final Queue<Node> tooDeep = new ArrayDeque<>();

  private final List<Property> properties;
  private final List<Section> sections = new ArrayList<>();

  /**
   * @param terms how the IRIs of terms begin that the page describes with the resource, up to and
   *     with the hash, or {@code null} if it describes none
   * @param continued the IRIs of the properties of which a list has more values
   */
  DescriptionLayout(
      Graph graph,
      SpResource resource,
      String terms,
      OwnStatements own,
      Set<String> continued,
      Names names,
      Languages languages) {
    this.resource = resource;
    this.terms = terms;
    this.continued = continued;
    this.names = names;
    order = new ValueOrder(languages);
    blankNodes = new BlankNodes(graph);
    lists = new RdfLists(graph);
    for (Triple triple : graph.find().toList()) {
      if (!own.contains(triple)) {
        statements
            .computeIfAbsent(triple.getSubject(), any -> new LinkedHashMap<>())
            .computeIfAbsent(triple.getPredicate(), any -> new ArrayList<>())
            .add(triple.getObject());
        objects.add(triple.getObject());
        predicates.add(triple.getPredicate());
      }
    }
    Node thing = NodeFactory.createURI(resource.uri());
    properties = propertiesOf(thing, 0);
    addSections(thing);
  }

  /** The properties of the resource itself. */
  List<Property> properties() {
    return properties;
  }

  /** The other subjects. */
  List<Section> sections() {
    return sections;
  }

  /**
   * The name of an anchor of SPieGeL itself. On a page with terms it has a character that no IRI
   * can have. So a link to a term never ends up there, not even if the term is not on the page.
   */
  String ownAnchor(String name) {
    return terms == null ? name : "^" + name;
  }

  /**
   * The anchor of a term, or {@code null} if it is none. A browser looks for the fragment with
   * everything outside ASCII percent-encoded, and then for the fragment with everything decoded. So
   * one that has both is only found in the first form.
   */
  private String termAnchor(Node node) {
    String fragment = fragment(node);
    if (fragment == null) {
      return null;
    }
    String anchor =
        fragment.contains("%")
            ? NOT_ASCII
                .matcher(fragment)
                .replaceAll(found -> URLEncoder.encode(found.group(), StandardCharsets.UTF_8))
            : fragment;
    // Two IRIs that only differ in their encoding are the same to a browser
    return termAnchors.add(anchor) ? anchor : null;
  }

  /** What follows the hash in the IRI of a term, or {@code null} if it is none. */
  private String fragment(Node node) {
    return terms != null
            && node.isURI()
            && node.getURI().startsWith(terms)
            && node.getURI().length() > terms.length()
        ? node.getURI().substring(terms.length())
        : null;
  }

  /**
   * The properties and classes for which a description has no label. The properties come first,
   * because without a label they are harder to understand.
   */
  static SequencedSet<String> unnamedTerms(Graph graph, OwnStatements own) {
    Set<String> properties = new TreeSet<>();
    Set<String> classes = new TreeSet<>();
    for (Triple triple : graph.find().toList()) {
      if (!own.contains(triple)) {
        properties.add(triple.getPredicate().getURI());
        if (triple.getPredicate().equals(TYPE) && triple.getObject().isURI()) {
          classes.add(triple.getObject().getURI());
        }
      }
    }
    SequencedSet<String> terms = new LinkedHashSet<>(properties);
    terms.addAll(classes);
    terms.removeIf(term -> !Labels.isMissing(graph, NodeFactory.createURI(term)));
    return terms;
  }

  private void addSections(Node thing) {
    List<Node> others = new ArrayList<>();
    List<Node> blank = new ArrayList<>();
    for (Node subject : statements.keySet()) {
      if (subject.isBlank()) {
        blank.add(subject);
      } else if (!subject.equals(thing) && !isOnlyNamed(subject)) {
        others.add(subject);
      }
    }
    others.sort(Comparator.comparing(Node::getURI));
    for (Node other : others) {
      sections.add(
          new Section(names.ofResource(other), null, termAnchor(other), propertiesOf(other, 0)));
    }
    addTooDeep();
    // First those to which nothing refers, because the others are probably nested in them
    blank.sort(
        Comparator.<Node, Boolean>comparing(objects::contains).thenComparing(blankNodes::compare));
    for (Node node : blank) {
      if (!written.contains(node) && !lists.isCell(node)) {
        addSection(node);
        addTooDeep();
      }
    }
  }

  private void addTooDeep() {
    while (!tooDeep.isEmpty()) {
      Node node = tooDeep.remove();
      if (!written.contains(node)) {
        addSection(node);
      }
    }
  }

  private void addSection(Node blank) {
    written.add(blank);
    String anchor = anchor(blank);
    sections.add(
        new Section(null, names.labelOf(blank).orElse(null), anchor, propertiesOf(blank, 0)));
  }

  /**
   * Whether a description only says what a linked resource or a property is called and what kind it
   * is. A term of the page is never left out, because a link can lead to it.
   */
  private boolean isOnlyNamed(Node subject) {
    return fragment(subject) == null
        && (objects.contains(subject) || predicates.contains(subject))
        && statements.get(subject).entrySet().stream()
            .allMatch(
                entry ->
                    entry.getKey().equals(TYPE)
                        ? entry.getValue().stream().allMatch(Node::isURI)
                        : Labels.KINDS.contains(entry.getKey())
                            && entry.getValue().stream().allMatch(Node::isLiteral));
  }

  private List<Property> propertiesOf(Node subject, int depth) {
    record Unwritten(Property property, Node predicate, List<Node> values) {}
    boolean isResource = subject.isURI() && subject.getURI().equals(resource.uri());
    Map<Node, List<Node>> own = new LinkedHashMap<>(statements.getOrDefault(subject, Map.of()));
    if (isResource) {
      continued.forEach(
          property -> own.computeIfAbsent(NodeFactory.createURI(property), any -> List.of()));
    }
    // Sorted before the values are written, because blank nodes are written where they come first
    return own.entrySet().stream()
        .map(
            entry ->
                new Unwritten(
                    new Property(
                        names.ofProperty(entry.getKey()),
                        List.of(),
                        isResource ? listOf(entry.getKey()) : null),
                    entry.getKey(),
                    entry.getValue()))
        .sorted(Comparator.comparing(Unwritten::property, order.properties()))
        .toList()
        .stream()
        .map(
            unwritten ->
                new Property(
                    unwritten.property().name(),
                    valuesOf(unwritten.predicate(), unwritten.values(), depth),
                    unwritten.property().list()))
        .toList();
  }

  /** The URL of the list with all values of a property, or {@code null} if these are all here. */
  private String listOf(Node property) {
    return resource.lists().stream()
        .filter(list -> list.property().equals(property.getURI()))
        .filter(list -> continued.contains(list.property()))
        .map(ResourceList::uri)
        .findFirst()
        .orElse(null);
  }

  private List<Value> valuesOf(Node predicate, List<Node> values, int depth) {
    boolean classes = predicate.equals(TYPE);
    List<Value> result = new ArrayList<>();
    values.stream()
        .filter(Node::isLiteral)
        .sorted(order::compare)
        .map(literal -> Value.of(literalOf(literal)))
        .forEach(result::add);
    values.stream()
        .filter(Node::isURI)
        .filter(value -> classes || lists.members(value) == null)
        .map(value -> classes ? names.ofTerm(value) : names.ofResource(value))
        .sorted(order.names())
        .map(Value::of)
        .forEach(result::add);
    values.stream()
        // The empty list is an IRI
        .filter(value -> value.isBlank() || (value.isURI() && !classes))
        .filter(value -> value.isBlank() || lists.members(value) != null)
        .sorted(this::compareBlank)
        .toList()
        .forEach(value -> result.add(nodeOf(value, depth + 1)));
    values.stream()
        .filter(Node::isTripleTerm)
        .map(BlankNodes::key)
        .sorted()
        .map(Value::of)
        .forEach(result::add);
    return result;
  }

  /** Nodes that look the same come in the order in which the page already has them. */
  private int compareBlank(Node left, Node right) {
    if (!left.isBlank() || !right.isBlank()) {
      return Boolean.compare(left.isBlank(), right.isBlank());
    }
    int order = blankNodes.compare(left, right);
    return order != 0
        ? order
        : Integer.compare(
            anchors.getOrDefault(left, Integer.MAX_VALUE),
            anchors.getOrDefault(right, Integer.MAX_VALUE));
  }

  private Value nodeOf(Node node, int depth) {
    List<Node> members = lists.members(node);
    if (members != null) {
      List<Value> items = new ArrayList<>();
      // One by one, because they already have an order
      members.forEach(member -> items.addAll(valuesOf(RDF.first.asNode(), List.of(member), depth)));
      return Value.of(items);
    }
    String anchor = anchor(node);
    if (written.contains(node) || (depth > MAX_DEPTH && statements.containsKey(node))) {
      if (!written.contains(node)) {
        tooDeep.add(node);
      }
      return Value.of(new Value.Reference(names.labelOf(node).orElse(null), anchor));
    }
    written.add(node);
    return Value.of(new Value.Nested(anchor, propertiesOf(node, depth)));
  }

  private String anchor(Node blank) {
    return ownAnchor("b" + anchors.computeIfAbsent(blank, any -> anchors.size() + 1));
  }

  private Value.Literal literalOf(Node literal) {
    String datatype = literal.getLiteralDatatypeURI();
    return new Value.Literal(
        Labels.textOf(literal),
        ValueOrder.speaksForItself(datatype) ? null : names.shorten(datatype),
        literal.getLiteralBaseDirection() == null
            ? null
            : literal.getLiteralBaseDirection().direction());
  }
}
