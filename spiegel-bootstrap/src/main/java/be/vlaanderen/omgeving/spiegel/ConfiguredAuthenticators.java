package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Authenticator;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Authenticators;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token.TokenAuthenticator;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.scheduling.TaskScheduler;

/** Checks the callers of each tenant with its identity provider, and keeps the keys up to date. */
final class ConfiguredAuthenticators implements Authenticators {

  /** Keys that are new enough are left alone. So this is how soon SPieGeL tries again. */
  private static final Duration INTERVAL = Duration.ofSeconds(30);

  private final Map<String, TokenAuthenticator> byProvider = new HashMap<>();
  private final TaskScheduler scheduler;

  ConfiguredAuthenticators(ConfigurationMapper.Result configuration, TaskScheduler scheduler) {
    this.scheduler = scheduler;
    for (TenantConfiguration tenant : configuration.rest().tenants()) {
      if (tenant.hasAccess()) {
        byProvider.computeIfAbsent(
            tenant.identityProvider(),
            name ->
                new TokenAuthenticator(
                    configuration.identityProviders().get(name), Clock.systemUTC()));
      }
    }
  }

  @Override
  public Optional<Authenticator> of(TenantConfiguration tenant) {
    return tenant.hasAccess()
        ? Optional.of(byProvider.get(tenant.identityProvider()))
        : Optional.empty();
  }

  /**
   * Reads the keys of every provider once, all at the same time, and then regularly. It returns
   * when each has been read or has failed, which takes a few seconds at most.
   */
  void start() {
    try (ExecutorService readings = Executors.newVirtualThreadPerTaskExecutor()) {
      byProvider.values().forEach(authenticator -> readings.execute(authenticator::renewKeys));
    }
    byProvider
        .values()
        .forEach(
            authenticator ->
                scheduler.scheduleWithFixedDelay(
                    authenticator::renewKeys, Instant.now().plus(INTERVAL), INTERVAL));
  }
}
