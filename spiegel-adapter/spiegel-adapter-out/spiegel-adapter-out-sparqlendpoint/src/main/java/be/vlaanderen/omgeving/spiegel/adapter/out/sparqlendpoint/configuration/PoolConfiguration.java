package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.time.Duration;
import java.util.Objects;

/**
 * The bounds on the use of a data source, per node (NFR-OPS-02).
 *
 * @param size the number of queries that may run at the same time
 * @param queue the number of descriptions that may wait for a place
 * @param maxWait how long a description may wait for a place
 */
public record PoolConfiguration(int size, int queue, Duration maxWait) {

  public PoolConfiguration {
    Objects.requireNonNull(maxWait, "maxWait");
  }
}
