package be.vlaanderen.omgeving.spiegel.application.port.out;

import java.time.Duration;
import java.util.Optional;

/** Tells under which version the descriptions of an endpoint are valid now (ADR 0020). */
public interface VersionPort {

  /**
   * A version, which the core does not interpret.
   *
   * @param value differs from that of every version with other descriptions
   * @param lifetime how long a description may be used, or empty if that is for as long as this is
   *     the version. With a lifetime, the data can change while the version stays the same
   */
  record Version(String value, Optional<Duration> lifetime) {}

  /**
   * Returns the current version.
   *
   * @param endpoint the key of the endpoint
   */
  Version current(String endpoint);
}
