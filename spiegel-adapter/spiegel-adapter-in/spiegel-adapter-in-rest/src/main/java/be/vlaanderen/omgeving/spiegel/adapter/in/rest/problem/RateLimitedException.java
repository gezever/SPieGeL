package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import java.time.Duration;

/** Refuses the request of a client that is over its limit. */
public final class RateLimitedException extends RuntimeException {

  private final Duration retryAfter;

  /**
   * @param retryAfter how long until the client's next request is allowed
   */
  public RateLimitedException(Duration retryAfter) {
    super(null, null, false, false);
    this.retryAfter = retryAfter;
  }

  Duration retryAfter() {
    return retryAfter;
  }
}
