package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.SKOS;

/** Finds what a resource is called in a graph. */
final class Labels {

  static {
    // Jena cannot start with one of its vocabularies, which would be the case here
    JenaSystem.init();
  }

  /** The properties that give a name, the best first. */
  static final List<Node> KINDS =
      List.of(SKOS.prefLabel.asNode(), RDFS.label.asNode(), DCTerms.title.asNode());

  private Labels() {}

  private record Candidate(Text text, int kind) {}

  /**
   * The label of a term in the best language. Among labels in that language, the property decides.
   *
   * @return the label, or empty if there is none that says anything
   */
  static Optional<Text> find(Graph graph, Node term, Languages languages) {
    Comparator<Candidate> bestFirst =
        Comparator.<Candidate>comparingInt(label -> languages.rank(label.text().language()))
            .thenComparingInt(Candidate::kind)
            .thenComparing(Candidate::text, languages.byPreference());
    Candidate best = null;
    for (int kind = 0; kind < KINDS.size(); kind++) {
      for (var triple : graph.find(term, KINDS.get(kind), Node.ANY).toList()) {
        Node label = triple.getObject();
        if (label.isLiteral() && !label.getLiteralLexicalForm().isBlank()) {
          Candidate candidate = new Candidate(textOf(label), kind);
          if (best == null || bestFirst.compare(candidate, best) < 0) {
            best = candidate;
          }
        }
      }
    }
    return Optional.ofNullable(best).map(Candidate::text);
  }

  static Text textOf(Node literal) {
    String language = literal.getLiteralLanguage();
    return new Text(literal.getLiteralLexicalForm(), language.isEmpty() ? null : language);
  }

  /** Whether a graph has no label of a term at all. */
  static boolean isMissing(Graph graph, Node term) {
    return KINDS.stream().noneMatch(kind -> graph.contains(term, kind, Node.ANY));
  }
}
