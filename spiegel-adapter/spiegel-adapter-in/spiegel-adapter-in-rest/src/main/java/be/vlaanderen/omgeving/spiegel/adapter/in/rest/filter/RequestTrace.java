package be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter;

import jakarta.servlet.ServletRequest;
import java.util.UUID;

/** What the log entry of a request needs to know, collected while the request is handled. */
public final class RequestTrace {

  private static final String ATTRIBUTE = RequestTrace.class.getName();

  private final UUID id = UUID.randomUUID();
  private String endpoint;
  private String reason;
  private Throwable failure;

  private RequestTrace() {}

  /** Returns the trace of a request, and creates it the first time. */
  public static RequestTrace of(ServletRequest request) {
    if (request.getAttribute(ATTRIBUTE) instanceof RequestTrace trace) {
      return trace;
    }
    RequestTrace trace = new RequestTrace();
    request.setAttribute(ATTRIBUTE, trace);
    return trace;
  }

  static boolean isPresent(ServletRequest request) {
    return request.getAttribute(ATTRIBUTE) != null;
  }

  /** The identifier of the request, in the log and in the {@code instance} of a problem. */
  public UUID id() {
    return id;
  }

  /** Sets the key of the endpoint that handles the request. */
  public void setEndpoint(String endpoint) {
    this.endpoint = endpoint;
  }

  /** Sets why a data source could not be used, in SPieGeL's own words. */
  public void setReason(String reason) {
    this.reason = reason;
  }

  /** Sets the unexpected failure of the request. */
  public void setFailure(Throwable failure) {
    this.failure = failure;
  }

  String endpoint() {
    return endpoint;
  }

  String reason() {
    return reason;
  }

  Throwable failure() {
    return failure;
  }
}
