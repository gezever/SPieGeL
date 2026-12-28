package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Keeps large responses from taking all memory (plan of feature 002, choice 20). Small ones are
 * never refused.
 */
@Component
class LargeResponses implements HandlerInterceptor, WebMvcConfigurer {

  /** From this number of bytes on, a response counts. */
  static final int LARGE_BODY = 32 * 1024;

  private static final String HELD = LargeResponses.class.getName() + ".held";
  private static final Duration RETRY_AFTER = Duration.ofSeconds(2);

  private final long room;
  private final AtomicLong held = new AtomicLong();

  /** An eighth of the memory. */
  LargeResponses() {
    this(Runtime.getRuntime().maxMemory() / 8);
  }

  /**
   * @param room the number of bytes that the large responses on their way may take together
   */
  LargeResponses(long room) {
    this.room = room;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this);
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
      throw new RetryLaterException(
          ProblemType.OVERLOADED,
          "The large responses that are being sent take too much memory",
          RETRY_AFTER);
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
}
