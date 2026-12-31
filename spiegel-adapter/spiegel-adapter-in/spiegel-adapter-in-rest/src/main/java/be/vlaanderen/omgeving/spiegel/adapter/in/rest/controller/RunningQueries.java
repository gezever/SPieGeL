package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Counts the queries that each client has running on this node, so that one client cannot take all
 * places of a data source. The address of a client is kept only while it has a query running.
 */
@Component
class RunningQueries {

  private static final Duration RETRY_AFTER = Duration.ofSeconds(1);

  private final ConcurrentMap<Key, Integer> running = new ConcurrentHashMap<>();

  private record Key(String client, String tenant) {}

  /**
   * Runs a query, unless the client has too many running.
   *
   * @param client tells clients apart. It can be an address, so it must not be logged (ADR 0018)
   * @param tenant the name of the tenant, whose endpoints share the limit
   * @param max the number of queries that the client may have running
   * @throws RetryLaterException if the client has that many already
   */
  <T> T run(String client, String tenant, int max, Supplier<T> query) {
    Key key = new Key(client, tenant);
    boolean[] allowed = {false};
    // In one step, because a query that is refused must not count, not even for a moment
    running.compute(
        key,
        (any, count) -> {
          int now = count == null ? 0 : count;
          allowed[0] = now < max;
          return allowed[0] ? Integer.valueOf(now + 1) : count;
        });
    if (!allowed[0]) {
      throw new RetryLaterException(
          ProblemType.RATE_LIMITED, "The client has too many queries running", RETRY_AFTER);
    }
    try {
      return query.get();
    } finally {
      running.computeIfPresent(key, (any, count) -> count == 1 ? null : count - 1);
    }
  }

  /** The number of clients that have a query running, for tests. */
  int clientCount() {
    return running.size();
  }
}
