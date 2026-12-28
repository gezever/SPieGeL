package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Bounds how many queries run on a data source at the same time, and how many descriptions wait for
 * a place (NFR-OPS-02).
 *
 * <p>A description waits for one place only. With that, it takes as many further places as are free
 * for its other queries, and never waits again. So it always finishes, also with more queries than
 * there are places, and it never fails halfway for lack of one.
 */
final class QueryPool {

  private final String dataSource;
  private final PoolConfiguration configuration;

  /** Fair, so that the description that waits longest goes first. */
  private final Semaphore places;

  private final AtomicInteger waiting = new AtomicInteger();

  QueryPool(String dataSource, PoolConfiguration configuration) {
    this.dataSource = dataSource;
    this.configuration = configuration;
    this.places = new Semaphore(configuration.size(), true);
  }

  /**
   * Runs the queries of one description, as many at the same time as there are places. When one
   * fails, or when there is enough, the others are interrupted.
   *
   * @param queries the queries; at least one
   * @param enough whether the result is complete enough to stop
   * @throws SourceOverloadedException if there is no place, and none comes free in time
   */
  void run(List<Runnable> queries, BooleanSupplier enough) {
    int taken = 0;
    BlockingQueue<Optional<Throwable>> outcomes = new LinkedBlockingQueue<>();
    List<Thread> workers = new ArrayList<>();
    try {
      waitForPlace();
      taken = 1;
      while (taken < queries.size() && takeFreePlace()) {
        taken++;
      }
      Queue<Runnable> remaining = new ConcurrentLinkedQueue<>(queries);
      for (int i = 0; i < taken; i++) {
        workers.add(Thread.startVirtualThread(() -> work(remaining, enough, outcomes)));
      }
      for (int i = 0; i < taken && !enough.getAsBoolean(); i++) {
        Optional<Throwable> failure = outcomes.take();
        if (failure.isPresent() && !enough.getAsBoolean()) {
          rethrow(failure.get());
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new SourceFailedException("Data source '" + dataSource + "': interrupted");
    } finally {
      workers.forEach(Thread::interrupt);
      // Every worker gives its own place back. Without a worker, nobody else would.
      places.release(taken - workers.size());
    }
  }

  /**
   * Runs queries on one place, until there are none left. It is a thread and not a task of an
   * executor, because a task that is cancelled before it starts would never give its place back.
   */
  private void work(
      Queue<Runnable> remaining,
      BooleanSupplier enough,
      BlockingQueue<Optional<Throwable>> outcomes) {
    Throwable failure = null;
    try {
      Runnable query = remaining.poll();
      while (query != null && !enough.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
        query.run();
        query = remaining.poll();
      }
    } catch (Throwable e) {
      failure = e;
    } finally {
      places.release();
      outcomes.add(Optional.ofNullable(failure));
    }
  }

  private void waitForPlace() throws InterruptedException {
    if (takeFreePlace()) {
      return;
    }
    try {
      if (waiting.incrementAndGet() > configuration.queue()) {
        throw overloaded("the queue is full");
      }
      if (!places.tryAcquire(configuration.maxWait().toMillis(), TimeUnit.MILLISECONDS)) {
        throw overloaded("no place within " + configuration.maxWait().toMillis() + " ms");
      }
    } finally {
      waiting.decrementAndGet();
    }
  }

  /** Takes a place if one is free. With a time-out, even zero, nobody overtakes who waits. */
  private boolean takeFreePlace() throws InterruptedException {
    return places.tryAcquire(0, TimeUnit.MILLISECONDS);
  }

  private SourceOverloadedException overloaded(String reason) {
    return new SourceOverloadedException(
        "Data source '" + dataSource + "' is overloaded: " + reason, configuration.maxWait());
  }

  private static void rethrow(Throwable failure) {
    if (failure instanceof Error error) {
      throw error;
    }
    throw (RuntimeException) failure;
  }

  int freePlaces() {
    return places.availablePermits();
  }
}
