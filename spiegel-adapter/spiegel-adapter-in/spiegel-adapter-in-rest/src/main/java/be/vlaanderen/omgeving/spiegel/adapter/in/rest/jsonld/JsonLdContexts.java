package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContext.Definition;
import java.net.URI;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The published versions of a tenant's context.
 *
 * @param files the content of each file, as it is
 * @param inUse the version to which descriptions refer
 * @param current the context of that version
 */
public record JsonLdContexts(
    Map<ContextVersion, String> files, ContextVersion inUse, JsonLdContext current) {

  /** The first segment of the path of every context, which no endpoint can have (FR-4). */
  public static final String FOLDER = "context";

  /** Where a tenant's contexts are, below its base. */
  public static final PathTemplate PATH = PathTemplate.parse("/" + FOLDER + "/{file}");

  private static final String EXTENSION = ".jsonld";

  public JsonLdContexts {
    files = Map.copyOf(files);
  }

  /** The name of the file with a version, which is also the last segment of its URL. */
  public static String fileName(ContextVersion version) {
    return version + EXTENSION;
  }

  /**
   * Whether an endpoint with this path would get the requests for a context. Spring prefers the
   * longest of two paths with the same number of variables, so <code>/{id}/v1.0</code> with the
   * suffix {@code .jsonld} comes before {@link #PATH}.
   */
  public static boolean areHiddenBy(PathTemplate path) {
    return path.matchesPlain(FOLDER, last -> isFileName(last) || isFileName(last + EXTENSION));
  }

  private static boolean isFileName(String name) {
    return versionOf(name) != null;
  }

  /** The version in the name of a file, or {@code null} if it is not the name of a context. */
  private static ContextVersion versionOf(String name) {
    return name.endsWith(EXTENSION)
        ? ContextVersion.parse(name.substring(0, name.length() - EXTENSION.length()))
        : null;
  }

  /** Makes the writer for the descriptions of a tenant, with the context in use. */
  public JsonLdWriter writer(URI base) {
    return new JsonLdWriter(current, base + "/" + FOLDER + "/" + fileName(inUse));
  }

  /**
   * Reads the files of a tenant, and checks that no published version is missing or has changed its
   * meaning in a later one.
   *
   * @param files the content of each file, by its name
   * @param inUse the version to use, or {@code null} for the highest
   * @param violations gets everything that is wrong
   * @return the contexts, or {@code null} if there is no usable one
   */
  public static JsonLdContexts read(
      Map<String, String> files, String inUse, Consumer<String> violations) {
    NavigableMap<ContextVersion, String> texts = new TreeMap<>();
    new TreeMap<>(files)
        .forEach(
            (name, text) -> {
              ContextVersion version = versionOf(name);
              if (version == null) {
                violations.accept(
                    name + ": the name is not that of a version, such as v1.0" + EXTENSION);
              } else {
                texts.put(version, text);
              }
            });
    if (texts.isEmpty()) {
      if (files.isEmpty()) {
        violations.accept("there is no context");
      }
      return null;
    }
    checkNoneIsMissing(texts, violations);
    NavigableMap<ContextVersion, JsonLdContext> contexts = parse(texts, violations);
    checkMinorVersionsOnlyAdd(contexts, violations);

    ContextVersion version = inUse == null ? texts.lastKey() : ContextVersion.parse(inUse);
    if (version == null || !texts.containsKey(version)) {
      violations.accept("the version '" + inUse + "' to use does not exist");
      return null;
    }
    JsonLdContext current = contexts.get(version);
    return current == null ? null : new JsonLdContexts(texts, version, current);
  }

  private static NavigableMap<ContextVersion, JsonLdContext> parse(
      Map<ContextVersion, String> texts, Consumer<String> violations) {
    NavigableMap<ContextVersion, JsonLdContext> contexts = new TreeMap<>();
    texts.forEach(
        (version, text) -> {
          try {
            contexts.put(version, JsonLdContext.parse(text));
          } catch (IllegalArgumentException e) {
            violations.accept(version + EXTENSION + ": " + e.getMessage());
          }
        });
    return contexts;
  }

  private static void checkNoneIsMissing(
      NavigableMap<ContextVersion, String> texts, Consumer<String> violations) {
    ContextVersion last = null;
    for (ContextVersion version : texts.keySet()) {
      ContextVersion nextMinor =
          last == null ? null : new ContextVersion(last.major(), last.minor() + 1);
      ContextVersion nextMajor = new ContextVersion(last == null ? 1 : last.major() + 1, 0);
      if (!version.equals(nextMinor) && !version.equals(nextMajor)) {
        boolean sameMajor = last != null && version.major() == last.major();
        violations.accept("version " + (sameMajor ? nextMinor : nextMajor) + " is missing");
      }
      last = version;
    }
  }

  private static void checkMinorVersionsOnlyAdd(
      NavigableMap<ContextVersion, JsonLdContext> contexts, Consumer<String> violations) {
    contexts.forEach(
        (version, context) -> {
          Map.Entry<ContextVersion, JsonLdContext> before = contexts.lowerEntry(version);
          if (before == null || before.getKey().major() != version.major()) {
            return;
          }
          new TreeMap<>(before.getValue().definitions())
              .forEach(
                  (name, older) -> {
                    Definition newer = context.definitions().get(name);
                    if (!older.equals(newer)) {
                      violations.accept(
                          "%s%s: '%s' %s %s"
                              .formatted(
                                  version,
                                  EXTENSION,
                                  name,
                                  newer == null ? "of " + before.getKey() : "is not the same as in",
                                  newer == null ? "is missing" : before.getKey()));
                    }
                  });
        });
  }
}
