package be.vlaanderen.omgeving.spiegel;

import java.util.LinkedHashMap;

/**
 * A text in the configuration, once or per language: {@code name: Example}, or {@code name: { nl:
 * Voorbeeld, en: Example }}. The keys are language tags, or an empty text for a text without one.
 *
 * <p>It is a class of its own, because Spring then binds a map to it, and turns one text into it
 * with {@link #valueOf}.
 */
public class TextPerLanguage extends LinkedHashMap<String, String> {

  public static TextPerLanguage valueOf(String text) {
    TextPerLanguage texts = new TextPerLanguage();
    texts.put("", text);
    return texts;
  }
}
