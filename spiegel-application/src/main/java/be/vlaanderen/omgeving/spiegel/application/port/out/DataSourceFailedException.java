package be.vlaanderen.omgeving.spiegel.application.port.out;

/**
 * Thrown when a data source fails, refuses a request or gives an answer that cannot be used.
 *
 * <p>The message is meant for the log. It never holds the data source's own message or the text of
 * a query.
 */
public class DataSourceFailedException extends RuntimeException {

  public DataSourceFailedException(String message) {
    super(message);
  }
}
