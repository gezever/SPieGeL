package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;

/**
 * The list of all values that a resource has for one property, as far as they are IRIs. It is
 * published in pages (ADR 0015).
 *
 * <p>The inbound adapter chooses the URIs. The core only states them, and does not know how a
 * request for a page looks.
 *
 * @param property the IRI of the property
 * @param uri the URI of the list
 * @param pages the beginning of the URI of each page, to which its number is added
 */
public record ResourceList(String property, String uri, String pages) {

  public ResourceList {
    Objects.requireNonNull(property, "property");
    Objects.requireNonNull(uri, "uri");
    Objects.requireNonNull(pages, "pages");
  }

  /** The URI of a page. */
  public String pageUri(int number) {
    return pages + number;
  }
}
