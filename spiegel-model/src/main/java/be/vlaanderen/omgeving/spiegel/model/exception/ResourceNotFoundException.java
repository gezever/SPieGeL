package be.vlaanderen.omgeving.spiegel.model.exception;

import be.vlaanderen.omgeving.spiegel.model.SpResource;

/** Thrown when no resource is known for a requested IRI. */
public class ResourceNotFoundException extends RuntimeException {

  private final SpResource spResource;
  private final boolean fromCache;

  /**
   * @param spResource the resource
   * @param fromCache whether this was already known, so that no data source was asked
   */
  public ResourceNotFoundException(SpResource spResource, boolean fromCache) {
    super("No resource found for resource " + spResource);
    this.spResource = spResource;
    this.fromCache = fromCache;
  }

  public SpResource getResource() {
    return spResource;
  }

  public boolean isFromCache() {
    return fromCache;
  }
}
