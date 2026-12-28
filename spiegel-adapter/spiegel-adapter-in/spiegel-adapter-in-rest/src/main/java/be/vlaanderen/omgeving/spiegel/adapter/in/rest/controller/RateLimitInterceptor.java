package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses the requests of a client that is over its limit (ADR 0022). Spring calls it once the
 * endpoint is known, and before the controller. The limits are an aid: when they cannot be checked,
 * the request is answered.
 */
@Slf4j
@Component
class RateLimitInterceptor implements HandlerInterceptor, WebMvcConfigurer {

  private final RateLimitPort limits;

  RateLimitInterceptor(RateLimitPort limits) {
    this.limits = limits;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this);
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (handler instanceof HandlerMethod method
        && method.getBean() instanceof EndpointController controller) {
      // What is not a URL of the endpoint after all gets its 404 here, and does not count
      controller.route().read(request);
      Optional<Duration> wait = count(request, controller);
      if (wait.isPresent()) {
        throw new RetryLaterException(
            ProblemType.RATE_LIMITED, "The client is over its limit", wait.get());
      }
    }
    return true;
  }

  private Optional<Duration> count(HttpServletRequest request, EndpointController controller) {
    try {
      return limits.count(
          ClientAddress.of(request.getRemoteAddr()),
          controller.route().tenant().name(),
          controller.kind());
    } catch (RuntimeException e) {
      log.warn("The limits per client cannot be checked", e);
      return Optional.empty();
    }
  }
}
