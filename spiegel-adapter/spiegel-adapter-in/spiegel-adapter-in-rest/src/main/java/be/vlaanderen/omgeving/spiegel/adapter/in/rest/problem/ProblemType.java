package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;

/** The kinds of problem that SPieGeL answers with (ADR 0016). Their URIs are a public contract. */
public enum ProblemType {
  INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Invalid request"),
  NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
  NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Not acceptable"),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error"),
  SOURCE_ERROR(HttpStatus.BAD_GATEWAY, "A data source failed"),
  SOURCE_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "A data source did not answer in time");

  private static final String NAMESPACE = "https://w3id.org/spiegel/problem/";

  private final HttpStatus status;
  private final String title;

  ProblemType(HttpStatus status, String title) {
    this.status = status;
    this.title = title;
  }

  URI uri() {
    return URI.create(NAMESPACE + name().toLowerCase(Locale.ROOT).replace('_', '-'));
  }

  HttpStatus status() {
    return status;
  }

  String title() {
    return title;
  }

  /** The type that fits a status which SPieGeL did not choose itself. */
  static ProblemType ofStatus(int status) {
    for (ProblemType type : values()) {
      if (type.status.value() == status) {
        return type;
      }
    }
    return status >= 400 && status < 500 ? INVALID_REQUEST : INTERNAL_ERROR;
  }
}
