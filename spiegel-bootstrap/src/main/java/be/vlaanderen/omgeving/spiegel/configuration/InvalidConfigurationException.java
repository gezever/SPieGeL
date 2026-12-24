package be.vlaanderen.omgeving.spiegel.configuration;

import java.util.List;

/** Thrown at start-up when the configuration breaks one or more rules. */
public class InvalidConfigurationException extends RuntimeException {

  private final List<String> violations;

  public InvalidConfigurationException(List<String> violations) {
    super("The configuration is not valid: " + String.join("; ", violations));
    this.violations = List.copyOf(violations);
  }

  public List<String> violations() {
    return violations;
  }
}
