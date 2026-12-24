package be.vlaanderen.omgeving.spiegel.application.port.out;

/** Thrown when a data source does not answer within its configured time-out. */
public class DataSourceTimeoutException extends RuntimeException {

  public DataSourceTimeoutException(String message) {
    super(message);
  }
}
