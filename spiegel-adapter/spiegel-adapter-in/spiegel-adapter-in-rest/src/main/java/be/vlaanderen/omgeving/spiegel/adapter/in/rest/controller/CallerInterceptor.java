package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Authenticator;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Authenticators;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Caller;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.KeyedHash;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.filter.RequestFilter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetAccessLevelUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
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
 * Finds out who the {@link Caller} is, and refuses the requests of a client that is over its limit
 * (ADR 0022). Spring calls it once the endpoint is known, and before the controller. The limits are
 * an aid: when they cannot be checked, the request is answered.
 */
@Slf4j
@Component
class CallerInterceptor implements HandlerInterceptor, WebMvcConfigurer {

  private final Authenticators authenticators;
  private final GetAccessLevelUseCase levels;
  private final RateLimitPort limits;
  private final KeyedHash hashes;

  CallerInterceptor(
      Authenticators authenticators,
      GetAccessLevelUseCase levels,
      RateLimitPort limits,
      RestAdapterConfiguration configuration) {
    this.authenticators = authenticators;
    this.levels = levels;
    this.limits = limits;
    this.hashes = configuration.hashes();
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
      String address = ClientAddress.of(request.getRemoteAddr());
      Caller caller;
      try {
        caller = caller(request, controller, address);
      } catch (ProblemException | RetryLaterException e) {
        // It counts as well, so that nobody can try without end
        checkLimit(address, controller);
        throw e;
      }
      caller.remember(request);
      if (!caller.isPublic()) {
        response.setHeader("X-Robots-Tag", "noindex");
      }
      checkLimit(caller.client(), controller);
    }
    return true;
  }

  private Caller caller(HttpServletRequest request, EndpointController controller, String address) {
    Authenticator authenticator = authenticators.of(controller.route().tenant()).orElse(null);
    if (authenticator == null) {
      return new Caller(UserContext.ANONYMOUS, AccessLevel.PUBLIC, address);
    }
    UserContext user;
    try {
      user = authenticator.authenticate(request);
    } catch (ProblemException | RetryLaterException e) {
      // What is wrong with it, and nothing that it holds
      RequestFilter.logRefusedToken(request, e.getMessage());
      throw e;
    }
    AccessLevel level = levels.getAccessLevel(user, controller.key());
    RequestFilter.addToLog(request, "spiegel.access_level", level.id());
    if (user.username().isEmpty()) {
      return new Caller(user, level, address);
    }
    String hash = hashes.hash(user.username());
    RequestFilter.addToLog(request, "user.hash", hash);
    return new Caller(user, level, hash);
  }

  private void checkLimit(String client, EndpointController controller) {
    Optional<Duration> wait;
    try {
      wait = limits.count(client, controller.route().tenant().name(), controller.kind());
    } catch (RuntimeException e) {
      log.warn("The limits per client cannot be checked", e);
      return;
    }
    if (wait.isPresent()) {
      throw new RetryLaterException(
          ProblemType.RATE_LIMITED, "The client is over its limit", wait.get());
    }
  }
}
