package be.vlaanderen.omgeving.spiegel.application.port.out;

import java.time.Duration;
import java.util.Optional;

/** Counts the requests of each client, against the limits of the tenant (ADR 0022). */
public interface RateLimitPort {

  /** The kinds of request that have a limit of their own. */
  enum Kind {
    DOCUMENT,
    REDIRECT,
    SPARQL
  }

  /**
   * Counts a request, unless the client is over its limit.
   *
   * @param client tells clients apart. It can be an address, so it must not be logged (ADR 0018)
   * @param tenant the name of the tenant
   * @return how long the client has to wait, or empty if this request is allowed
   */
  Optional<Duration> count(String client, String tenant, Kind kind);
}
