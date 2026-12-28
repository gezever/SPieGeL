package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * The same data at other URLs.
 *
 * @param canonical the URL of the page itself, without a format
 * @param formats the other formats
 * @param jsonLd the data as JSON-LD, ready to be put in the page, or {@code null} if JSON-LD cannot
 *     express it
 */
public record Links(String canonical, List<Format> formats, String jsonLd) {

  /**
   * @param label its name, for people
   */
  public record Format(String label, String url, String type) {}

  /**
   * @param jsonLd the document in JSON-LD, or {@code null}
   */
  public static Links of(String canonical, List<Format> formats, String jsonLd) {
    // The same JSON, and nothing in it can end the block in which it is (AC-6.3)
    return new Links(canonical, formats, jsonLd == null ? null : jsonLd.replace("<", "\\u003c"));
  }
}
