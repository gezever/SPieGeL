package be.vlaanderen.omgeving.spiegel.model;

import java.util.Objects;

/**
 * A named view of a resource, such as a summary or a full description.
 *
 * @param name the name of the profile in the configuration of the endpoint
 */
public record Profile(String name) {

  public Profile {
    Objects.requireNonNull(name, "name");
  }
}
