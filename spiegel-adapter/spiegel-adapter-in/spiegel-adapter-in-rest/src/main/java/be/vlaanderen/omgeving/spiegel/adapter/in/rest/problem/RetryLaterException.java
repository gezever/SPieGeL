package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import java.time.Duration;

/** Refuses a request that can be answered later. */
public final class RetryLaterException extends RuntimeException {

  private final ProblemType type;
  private final Duration retryAfter;

  /**
   * @param reason why it is refused, for the log
   * @param retryAfter how long until it can be answered
   */
  public RetryLaterException(ProblemType type, String reason, Duration retryAfter) {
    super(reason, null, false, false);
    this.type = type;
    this.retryAfter = retryAfter;
  }

  ProblemType type() {
    return type;
  }

  Duration retryAfter() {
    return retryAfter;
  }
}
