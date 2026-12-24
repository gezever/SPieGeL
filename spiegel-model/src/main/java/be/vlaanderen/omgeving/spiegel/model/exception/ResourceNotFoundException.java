package be.vlaanderen.omgeving.spiegel.model.exception;

import be.vlaanderen.omgeving.spiegel.model.SpResource;

/** Thrown when there is no description of a requested resource. */
public class ResourceNotFoundException extends RuntimeException {

  private final transient SpResource resource;

  public ResourceNotFoundException(SpResource resource) {
    super("No description found for <" + resource.uri() + ">");
    this.resource = resource;
  }

  public SpResource getResource() {
    return resource;
  }
}
