package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.KeyedHash;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The number of queries of one client at the same time, and their hash (feature 008). */
class RunningQueriesTest {

  private final RunningQueries running = new RunningQueries();

  @Test
  @DisplayName("AC-5.6 the limit is that of one client and one tenant, and ends with the query")
  void countsPerClient() {
    String answer =
        running.run(
            "a",
            "one",
            1,
            () -> {
              assertThatThrownBy(() -> running.run("a", "one", 1, () -> "second"))
                  .isInstanceOf(RetryLaterException.class);
              return running.run("b", "one", 1, () -> "b") + running.run("a", "two", 1, () -> "a");
            });

    assertThat(answer).isEqualTo("ba");
    assertThat(running.clientCount()).isZero();
  }

  @Test
  @DisplayName("AC-5.6 a query that fails gives its place back")
  void freesPlaceOfFailure() {
    assertThatThrownBy(
            () ->
                running.run(
                    "a",
                    "one",
                    1,
                    () -> {
                      throw new IllegalStateException("failed");
                    }))
        .hasMessage("failed");
    assertThat(running.clientCount()).isZero();
  }

  @Test
  @DisplayName("AC-5.6 there are never more than the limit, and refused queries do not count")
  void holdsUnderLoad() {
    AtomicInteger now = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    AtomicInteger done = new AtomicInteger();
    try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 20_000; i++) {
        threads.submit(
            () ->
                running.run(
                    "a",
                    "one",
                    3,
                    () -> {
                      peak.accumulateAndGet(now.incrementAndGet(), Math::max);
                      Thread.yield();
                      now.decrementAndGet();
                      return done.incrementAndGet();
                    }));
      }
    }
    assertThat(peak.get()).isBetween(1, 3);
    assertThat(done.get()).isPositive();
    assertThat(running.clientCount()).isZero();
  }

  @Test
  @DisplayName("AC-5.10 hashes can be compared with the same secret only")
  void hashesQueries() {
    KeyedHash hash = KeyedHash.of("secret");
    assertThat(hash.hash("ASK {}")).matches("[0-9a-f]{64}").isEqualTo(hash.hash("ASK {}"));
    assertThat(KeyedHash.of("secret").hash("ASK {}")).isEqualTo(hash.hash("ASK {}"));
    assertThat(hash.hash("ASK { }")).isNotEqualTo(hash.hash("ASK {}"));
    for (String none : new String[] {null, "", " "}) {
      assertThat(KeyedHash.of(none).hash("ASK {}")).isNotEqualTo(KeyedHash.of(none).hash("ASK {}"));
    }
  }
}
