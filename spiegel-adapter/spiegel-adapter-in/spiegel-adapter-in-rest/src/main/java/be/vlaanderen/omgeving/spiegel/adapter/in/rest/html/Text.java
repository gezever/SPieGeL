package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

/**
 * A text on a page.
 *
 * @param text the text itself
 * @param language its language tag, or {@code null} if it has none
 */
public record Text(String text, String language) {

  static Text plain(String text) {
    return new Text(text, null);
  }
}
