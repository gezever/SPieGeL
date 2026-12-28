package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Shortens the IRIs of one description with the prefixes of a context.
 *
 * <p>JSON-LD takes every IRI whose scheme is a prefix for a prefixed name, unless {@code //}
 * follows. An IRI such as {@code <skos:Concept>}, from data in which the declaration of the prefix
 * was forgotten, would thus become another one. Such a prefix is switched off in this document.
 */
final class PrefixedNames {

  private final Map<String, String> prefixes;
  private final Set<String> switchedOff = new TreeSet<>();
  private final Map<String, String> cache = new HashMap<>();

  PrefixedNames(Map<String, String> prefixes, Graph graph) {
    this.prefixes = new HashMap<>(prefixes);
    Iterator<Triple> triples = graph.find();
    while (triples.hasNext()) {
      Triple triple = triples.next();
      check(triple.getSubject());
      check(triple.getPredicate());
      check(triple.getObject());
    }
    this.prefixes.keySet().removeAll(switchedOff);
  }

  private void check(Node term) {
    String iri =
        term.isURI() ? term.getURI() : term.isLiteral() ? term.getLiteralDatatypeURI() : null;
    if (iri == null) {
      return;
    }
    int colon = iri.indexOf(':');
    if (colon > 0 && !iri.startsWith("//", colon + 1)) {
      String scheme = iri.substring(0, colon);
      if (prefixes.containsKey(scheme)) {
        switchedOff.add(scheme);
      }
    }
  }

  /** The prefixes that must not be used in this document, in alphabetical order. */
  Set<String> switchedOff() {
    return switchedOff;
  }

  /** The prefixed name of an IRI, with the longest prefix that fits, or else the IRI itself. */
  String of(String iri) {
    return cache.computeIfAbsent(iri, this::shorten);
  }

  private String shorten(String iri) {
    String name = iri;
    int longest = 0;
    for (Map.Entry<String, String> prefix : prefixes.entrySet()) {
      String start = prefix.getValue();
      int length = start.length();
      // Two prefixes for the same IRI: the first in the alphabet, on every node
      boolean better =
          length > longest
              || (length == longest && prefix.getKey().compareTo(name.split(":", 2)[0]) < 0);
      if (better
          && iri.length() > length
          && iri.startsWith(start)
          && !iri.startsWith("//", length)) {
        name = prefix.getKey() + ":" + iri.substring(length);
        longest = length;
      }
    }
    return name;
  }
}
