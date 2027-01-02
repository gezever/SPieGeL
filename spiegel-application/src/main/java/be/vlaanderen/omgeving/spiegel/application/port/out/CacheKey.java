package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;

/**
 * Everything that determines a description, a page of a list, or the labels of a term (NFR-SEC-03,
 * ADR 0020).
 *
 * @param endpoint the key of the endpoint that describes the resource; it includes the tenant
 * @param resourceUri the URI of the resource
 * @param documentUri the URI of its document, because the description holds the links to it
 * @param profile the name of the profile, or {@code null} for a page, which is the same in each
 * @param pageUri the URI of the page, which holds its list and its number, or {@code null} for the
 *     description itself
 * @param accessLevel the level at which the description was read
 * @param version the version under which it is valid, as {@link VersionPort} gives it
 */
public record CacheKey(
    String endpoint,
    String resourceUri,
    String documentUri,
    String profile,
    String pageUri,
    AccessLevel accessLevel,
    String version) {

  /** The key for the labels of a term, such as a property. No description has the same one. */
  public static CacheKey ofLabels(
      String endpoint, String term, AccessLevel accessLevel, String version) {
    return new CacheKey(endpoint, term, "", null, null, accessLevel, version);
  }
}
