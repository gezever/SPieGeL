package be.vlaanderen.omgeving.spiegel.model.exception;

import java.time.Duration;

/** Thrown when there is no place for another query on a data source, so that none was sent. */
public class SourceOverloadedException extends SourceFailedException {

  private final Duration retryAfter;

  /**
   * @param message which data source is overloaded, for the log
   * @param retryAfter after how long there may be a place again
   */
  public SourceOverloadedException(String message, Duration retryAfter) {
    super(message);
    this.retryAfter = retryAfter;
  }

  public Duration retryAfter() {
    return retryAfter;
  }
}
