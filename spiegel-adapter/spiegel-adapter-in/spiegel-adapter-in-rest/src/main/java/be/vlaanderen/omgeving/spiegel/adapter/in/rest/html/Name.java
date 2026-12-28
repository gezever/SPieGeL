package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.regex.Pattern;
import org.apache.jena.graph.Node;

/**
 * What a page shows for an IRI.
 *
 * @param text its label, or a short or full form of the IRI itself
 * @param iri the IRI
 * @param href the IRI if a visitor can follow it, or {@code null}
 */
public record Name(Text text, String iri, String href) {

  /** No other schemes, such as {@code javascript:}, and nothing that an IRI cannot hold. */
  private static final Pattern LINK =
      Pattern.compile("(?i:https?)://[^\\x00-\\x20\\x7f<>\"{}|^`\\\\]+");

  static Name of(Node node, Text text) {
    String iri = node.getURI();
    return new Name(text, iri, LINK.matcher(iri).matches() ? iri : null);
  }

  /** Whether the page also shows the IRI, because there is no link that has it. */
  public boolean showsIri() {
    return href == null && !text.text().equals(iri);
  }
}
