package be.vlaanderen.omgeving.spiegel.application.port.out;

import java.time.Duration;

/** Tells under which version the descriptions of an endpoint are valid now (ADR 0020). */
public interface VersionPort {

  /**
   * A version, which the core does not interpret.
   *
   * @param value differs from that of every version with other descriptions
   * @param lifetime how long a description may be used, also if the version stays the same
   */
  record Version(String value, Duration lifetime) {}

  /**
   * Returns the current version.
   *
   * @param endpoint the key of the endpoint
   */
  Version current(String endpoint);
}
