package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a context says, as far as SPieGeL supports it: the short names for predicates, classes and
 * datatypes, and the prefixes (FR-3 of feature 003).
 */
public final class JsonLdContext {

  private final Map<String, Definition> definitions;
  private final Map<PredicateAndKind, Term> terms = new HashMap<>();
  private final Map<String, String> names = new HashMap<>();
  private final Map<String, String> prefixes = new TreeMap<>();

  /**
   * @param definitions what each name in the context stands for, without {@code id} and {@code
   *     type}
   * @throws IllegalArgumentException if two names stand for the same
   */
  JsonLdContext(Map<String, Definition> definitions) {
    this.definitions = Map.copyOf(definitions);
    // In the order of the file, for the messages
    new LinkedHashMap<>(definitions).forEach(this::add);
  }

  /**
   * Reads a context.
   *
   * @param text the content of the file
   * @throws IllegalArgumentException if it is not valid, or holds something that SPieGeL does not
   *     support, with a message that says what
   */
  public static JsonLdContext parse(String text) {
    return new ContextReader(text).read();
  }

  private void add(String name, Definition definition) {
    switch (definition) {
      case Definition.Prefix prefix -> prefixes.put(name, prefix.iri());
      case Definition.Name type -> {
        String other = names.putIfAbsent(type.iri(), name);
        if (other != null) {
          throw new IllegalArgumentException(
              "'" + other + "' and '" + name + "' stand for the same IRI");
        }
      }
      case Definition.Predicate predicate -> {
        Term other =
            terms.putIfAbsent(
                new PredicateAndKind(predicate.iri(), predicate.kind()),
                new Term(name, predicate.set()));
        if (other == null && predicate.kind().equals(ValueKind.LANGUAGE)) {
          other = term(predicate.iri(), ValueKind.TEXT);
        } else if (other == null && predicate.kind().equals(ValueKind.TEXT)) {
          other = term(predicate.iri(), ValueKind.LANGUAGE);
        }
        if (other != null) {
          throw new IllegalArgumentException(
              "'"
                  + other.name()
                  + "' and '"
                  + name
                  + "' stand for the same predicate and kind of value");
        }
      }
    }
  }

  /** The term for values of a kind, or {@code null} if the context has none. */
  Term term(String predicate, ValueKind kind) {
    return terms.get(new PredicateAndKind(predicate, kind));
  }

  /** The names of classes and datatypes, by their IRI. */
  Map<String, String> names() {
    return Map.copyOf(names);
  }

  /** The IRIs for which the prefixes stand, by prefix. */
  Map<String, String> prefixes() {
    return Map.copyOf(prefixes);
  }

  /** What each name stands for, with IRIs in full. */
  Map<String, Definition> definitions() {
    return definitions;
  }

  /**
   * A short name for a predicate.
   *
   * @param set whether its value is always an array
   */
  record Term(String name, boolean set) {}

  private record PredicateAndKind(String predicate, ValueKind kind) {}

  /** What a name in a context stands for. Equal definitions mean the same, however written. */
  sealed interface Definition {

    record Prefix(String iri) implements Definition {}

    /** A class or a datatype. */
    record Name(String iri) implements Definition {}

    /**
     * @param set whether the value is always an array
     */
    record Predicate(String iri, ValueKind kind, boolean set) implements Definition {}
  }
}
