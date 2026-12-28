package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The version of a context. A higher minor version only adds to the one before it (FR-4 of feature
 * 003).
 */
public record ContextVersion(int major, int minor) implements Comparable<ContextVersion> {

  private static final Pattern TEXT = Pattern.compile("v([1-9]\\d{0,5})\\.(0|[1-9]\\d{0,5})");
  private static final Comparator<ContextVersion> ORDER =
      Comparator.comparingInt(ContextVersion::major).thenComparingInt(ContextVersion::minor);

  /**
   * Reads a version such as {@code v1.0}.
   *
   * @return the version, or {@code null} if the text is not one
   */
  public static ContextVersion parse(String text) {
    Matcher matcher = TEXT.matcher(text);
    return matcher.matches()
        ? new ContextVersion(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
        : null;
  }

  @Override
  public int compareTo(ContextVersion other) {
    return ORDER.compare(this, other);
  }

  @Override
  public String toString() {
    return "v" + major + "." + minor;
  }
}
