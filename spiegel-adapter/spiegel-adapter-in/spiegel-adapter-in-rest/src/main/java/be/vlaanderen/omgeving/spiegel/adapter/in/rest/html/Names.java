package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PageConfiguration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

/** Chooses the names that one page shows (FR-3 of feature 005). */
final class Names {

  /** The end of an IRI that can follow a prefix. With a slash or a hash, it would mislead. */
  private static final Pattern LOCAL_NAME = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{N}_.-]*");

  private final Graph description;
  private final List<Graph> termSources;
  private final List<Map<String, String>> prefixes;
  private final Languages languages;
  private final LinkTarget links;
  private final Map<Node, Optional<Text>> resources = new HashMap<>();
  private final Map<Node, Optional<Text>> terms = new HashMap<>();

  /**
   * @param description the description that the page shows
   * @param found labels of properties and classes from the data source of the tenant
   */
  Names(Graph description, Graph found, PageConfiguration pages) {
    this.description = description;
    termSources = new ArrayList<>(List.of(description, found));
    termSources.addAll(pages.labels());
    prefixes = List.of(pages.prefixes(), description.getPrefixMapping().getNsPrefixMap());
    languages = pages.languages();
    links = pages.links();
  }

  /** The label of a resource in the description, or else its IRI. */
  Name ofResource(Node resource) {
    return Name.of(
        resource, labelOf(resource).orElseGet(() -> Text.plain(resource.getURI())), links);
  }

  /** The label of a resource or a blank node in the description. */
  Optional<Text> labelOf(Node resource) {
    return resources.computeIfAbsent(
        resource, any -> Labels.find(description, resource, languages));
  }

  /** The label of a class or other term, also from the other sources, or else its IRI. */
  Name ofTerm(Node term) {
    return Name.of(term, findInAll(term).orElseGet(() -> Text.plain(term.getURI())), links);
  }

  /** The label of a property, or else its prefixed name, or else its IRI. */
  Name ofProperty(Node property) {
    return Name.of(
        property,
        findInAll(property).orElseGet(() -> Text.plain(shorten(property.getURI()))),
        links);
  }

  /** The label from the first source that has one. */
  private Optional<Text> findInAll(Node term) {
    return terms.computeIfAbsent(
        term,
        any ->
            termSources.stream()
                .flatMap(source -> Labels.find(source, term, languages).stream())
                .findFirst());
  }

  /** The prefixed name of an IRI, or the IRI itself if no prefix fits. */
  String shorten(String iri) {
    for (Map<String, String> source : prefixes) {
      String name = null;
      int longest = 0;
      for (Map.Entry<String, String> prefix : source.entrySet()) {
        String namespace = prefix.getValue();
        if (!prefix.getKey().isEmpty()
            && namespace.length() >= longest
            && iri.startsWith(namespace)
            && LOCAL_NAME.matcher(iri.substring(namespace.length())).matches()) {
          String candidate = prefix.getKey() + ":" + iri.substring(namespace.length());
          // Two prefixes for one namespace: the first in the alphabet, on every node
          if (namespace.length() > longest || name == null || candidate.compareTo(name) < 0) {
            name = candidate;
          }
          longest = namespace.length();
        }
      }
      if (name != null) {
        return name;
      }
    }
    return iri;
  }
}
