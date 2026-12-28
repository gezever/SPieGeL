package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Keeps large responses from taking all processors or all memory (plan of feature 002, choices 19
 * and 20). Small ones are never held up or refused.
 */
@Component
class LargeResponses implements HandlerInterceptor, WebMvcConfigurer {

  /** From this number of triples on, writing JSON-LD can take long. */
  static final int LARGE_GRAPH = 1_000;

  /** From this number of bytes on, a response counts. */
  static final int LARGE_BODY = 32 * 1024;

  private static final String HELD = LargeResponses.class.getName() + ".held";
  private static final Duration MAX_WAIT = Duration.ofSeconds(2);

  private final Semaphore turns;
  private final long room;
  private final AtomicLong held = new AtomicLong();

  /** Half of the processors, and an eighth of the memory. */
  LargeResponses() {
    this(
        Math.max(1, Runtime.getRuntime().availableProcessors() / 2),
        Runtime.getRuntime().maxMemory() / 8);
  }

  /**
   * @param writers the number of large descriptions that are written as JSON-LD at the same time
   * @param room the number of bytes that the large responses on their way may take together
   */
  LargeResponses(int writers, long room) {
    turns = new Semaphore(writers, true);
    this.room = room;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this);
  }

  /**
   * Writes a description, once it has its turn. The other formats do not wait: only the time for
   * JSON-LD grows with the square of the number of values of a property.
   *
   * @throws RetryLaterException if its turn does not come soon
   */
  byte[] write(RdfFormat format, int triples, Supplier<byte[]> writer) {
    if (format != RdfFormat.JSON_LD || triples <= LARGE_GRAPH) {
      return writer.get();
    }
    try {
      if (!turns.tryAcquire(MAX_WAIT.toMillis(), TimeUnit.MILLISECONDS)) {
        throw overloaded("Too many large descriptions are being written as JSON-LD");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting to write a description", e);
    }
    try {
      return writer.get();
    } finally {
      turns.release();
    }
  }

  /**
   * Counts a response until it has been sent. A client that reads slowly keeps it in memory. One
   * response is always allowed, however large.
   *
   * @throws RetryLaterException if there is no room for it
   */
  void hold(HttpServletRequest request, byte[] body) {
    long bytes = body.length;
    if (bytes < LARGE_BODY) {
      return;
    }
    long before =
        held.getAndUpdate(
            others -> others == 0 || others + bytes <= room ? others + bytes : others);
    if (before != 0 && before + bytes > room) {
      throw overloaded("The large responses that are being sent take too much memory");
    }
    request.setAttribute(HELD, bytes);
  }

  /** Spring calls this when the response has been sent, or the client has gone. */
  @Override
  public void afterCompletion(
      HttpServletRequest request, HttpServletResponse response, Object handler, Exception failure) {
    if (request.getAttribute(HELD) instanceof Long bytes) {
      request.removeAttribute(HELD);
      held.addAndGet(-bytes);
    }
  }

  private static RetryLaterException overloaded(String reason) {
    return new RetryLaterException(ProblemType.OVERLOADED, reason, MAX_WAIT);
  }
}
