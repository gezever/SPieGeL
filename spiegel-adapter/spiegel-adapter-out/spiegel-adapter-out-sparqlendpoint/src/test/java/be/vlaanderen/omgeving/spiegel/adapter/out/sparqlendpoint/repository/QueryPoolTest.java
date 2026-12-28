package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Who gets a place in the pool, and when it comes back (feature 002, FR-5). */
class QueryPoolTest {

  private final QueryPool pool =
      new QueryPool("store", new PoolConfiguration(4, 20, Duration.ofMillis(20)));

  @Test
  @DisplayName("AC-4.7 no place is ever lost or used twice, whatever fails or is interrupted")
  void keepsPlaces() throws InterruptedException {
    AtomicInteger running = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    List<Thread> requests = new ArrayList<>();
    for (int i = 0; i < 2_000; i++) {
      requests.add(Thread.startVirtualThread(() -> request(running, peak)));
      if (i % 7 == 0) {
        requests.get(ThreadLocalRandom.current().nextInt(requests.size())).interrupt();
      }
      if (i % 20 == 0) {
        Thread.sleep(1);
      }
    }
    for (Thread request : requests) {
      request.join();
    }

    assertTimeoutPreemptively(
        Duration.ofSeconds(5),
        () -> {
          while (pool.freePlaces() != 4) {
            Thread.sleep(5);
          }
        });
    Thread.sleep(50);
    assertEquals(4, pool.freePlaces());
    assertEquals(4, peak.get());
  }

  private void request(AtomicInteger running, AtomicInteger peak) {
    AtomicInteger done = new AtomicInteger();
    Runnable query =
        () -> {
          peak.accumulateAndGet(running.incrementAndGet(), Math::max);
          try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(3));
            if (ThreadLocalRandom.current().nextInt(4) == 0) {
              throw new SourceFailedException("a failure");
            }
            done.incrementAndGet();
          } catch (InterruptedException e) {
            throw new SourceFailedException("interrupted");
          } finally {
            running.decrementAndGet();
          }
        };
    try {
      pool.run(List.of(query, query, query), () -> done.get() == 2);
    } catch (SourceFailedException e) {
      // As intended
    }
  }
}
