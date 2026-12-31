package be.vlaanderen.omgeving.spiegel.model.exception;

import java.util.OptionalInt;

/**
 * Thrown when a caller's query cannot be run, because of the query itself. It never holds any text
 * of the query.
 */
public class InvalidQueryException extends RuntimeException {

  /** What is wrong with the query. */
  public enum Reason {
    TOO_LONG,
    TOO_DEEP,
    SYNTAX,
    UNKNOWN_PREFIX,
    UPDATE,
    SERVICE,
    /** It is valid, but the data source cannot run it. */
    REFUSED_BY_SOURCE
  }

  private final Reason reason;
  private final int line;
  private final int column;

  /** An error without a place. */
  public InvalidQueryException(Reason reason) {
    this(reason, 0, 0);
  }

  /**
   * @param line the line of the error, from 1; anything lower if it is not known
   * @param column the column of the error, from 1
   */
  public InvalidQueryException(Reason reason, int line, int column) {
    super(reason.name(), null, false, false);
    this.reason = reason;
    this.line = line;
    this.column = column;
  }

  public Reason reason() {
    return reason;
  }

  public OptionalInt line() {
    return isPlaced() ? OptionalInt.of(line) : OptionalInt.empty();
  }

  public OptionalInt column() {
    return isPlaced() ? OptionalInt.of(column) : OptionalInt.empty();
  }

  private boolean isPlaced() {
    return line > 0 && column > 0;
  }
}
