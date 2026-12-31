package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;

/**
 * Says that a data source refused a query with status {@code 400}. For a query from the
 * configuration that is a failure like any other. For one of a caller it is the caller's.
 */
final class RefusedQueryException extends SourceFailedException {

  RefusedQueryException(String message) {
    super(message);
  }
}
