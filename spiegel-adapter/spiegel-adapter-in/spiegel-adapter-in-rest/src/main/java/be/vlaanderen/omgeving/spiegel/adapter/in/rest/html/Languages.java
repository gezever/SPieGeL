package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.Collection;
import java.util.Comparator;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The languages of a tenant, in its order of preference.
 *
 * @param tags language tags, such as {@code nl}; at least one
 */
public record Languages(List<String> tags) {

  /** The languages that SPieGeL itself speaks. */
  private static final List<String> SPOKEN = List.of("nl", "en");

  public Languages {
    tags = List.copyOf(tags);
  }

  /** Whether a text is a language tag. No language has a name of more than three letters. */
  public static boolean isTag(String tag) {
    try {
      new Locale.Builder().setLanguageTag(tag);
      return tag.matches("[A-Za-z]{2,3}(-.*)?");
    } catch (IllformedLocaleException e) {
      return false;
    }
  }

  /** The language of SPieGeL's own texts for this tenant: the first that it speaks, or English. */
  String spoken() {
    return tags.stream()
        .map(tag -> tag.toLowerCase(Locale.ROOT).split("-", 2)[0])
        .filter(SPOKEN::contains)
        .findFirst()
        .orElse("en");
  }

  /**
   * How well a language suits this tenant: the lower, the better. The languages of the tenant come
   * first, and {@code nl} also stands for {@code nl-BE} (RFC 4647, basic filtering). Then comes a
   * text without a language, and then any other.
   *
   * @param language a language tag, or {@code null}
   */
  int rank(String language) {
    if (language == null) {
      return 2 * tags.size();
    }
    for (int i = 0; i < tags.size(); i++) {
      String tag = tags.get(i);
      if (language.equalsIgnoreCase(tag)) {
        return 2 * i;
      }
      if (language.regionMatches(true, 0, tag + "-", 0, tag.length() + 1)
          // An exact match with a later language is better
          && tags.stream().noneMatch(language::equalsIgnoreCase)) {
        return 2 * i + 1;
      }
    }
    return 2 * tags.size() + 1;
  }

  /** The best of several texts. */
  Optional<Text> best(Collection<Text> texts) {
    return texts.stream().min(byPreference());
  }

  /** The best language first, and then by text, so that the choice is always the same. */
  Comparator<Text> byPreference() {
    return Comparator.<Text>comparingInt(text -> rank(text.language()))
        .thenComparing(text -> text.language() == null ? "" : text.language())
        .thenComparing(Text::text);
  }
}
