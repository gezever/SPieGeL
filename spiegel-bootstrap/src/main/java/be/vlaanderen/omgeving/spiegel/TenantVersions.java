package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.DataVersionReader;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.TaskScheduler;

/** Knows the version of every tenant, and reads the data version of those that have one. */
@Slf4j
final class TenantVersions implements VersionPort {

  private final Map<String, TenantVersion> byEndpoint = new HashMap<>();
  private final Map<TenantVersion, Duration> intervals = new HashMap<>();
  private final TaskScheduler scheduler;

  /**
   * @param configuration the configuration of the tenants
   * @param spiegelVersion the version of SPieGeL itself
   * @param scheduler runs tasks of different tenants independently of each other
   */
  TenantVersions(
      ConfigurationMapper.Result configuration, String spiegelVersion, TaskScheduler scheduler) {
    this.scheduler = scheduler;
    for (TenantConfiguration tenant : configuration.rest().tenants()) {
      TenantSettings settings = configuration.settings().get(tenant.name());
      TenantSettings.DataVersion dataVersion = settings.dataVersion();
      String configurationVersion =
          ConfigurationVersion.of(tenant, dataVersion, configuration.dataSources());
      log.atInfo()
          .addKeyValue("spiegel.tenant", tenant.name())
          .addKeyValue("spiegel.configuration_version", configurationVersion)
          .log("Tenant '{}' has configuration version {}", tenant.name(), configurationVersion);
      TenantVersion version =
          new TenantVersion(
              tenant.name(),
              configurationVersion + " " + spiegelVersion,
              settings.cacheLifetime(),
              dataVersion == null
                  ? null
                  : new DataVersionReader(
                      dataVersion.dataSource(), tenant.name(), dataVersion.query()));
      tenant.endpoints().forEach(endpoint -> byEndpoint.put(endpoint.key(), version));
      if (dataVersion != null) {
        intervals.put(version, dataVersion.interval());
      }
    }
  }

  @Override
  public Version current(String endpoint) {
    return byEndpoint.get(endpoint).current();
  }

  /**
   * Reads every data version once, all at the same time, and then at their intervals. It returns
   * when each has been read or has failed, which takes at most the longest time-out of their data
   * sources.
   */
  void start() {
    try (ExecutorService readings = Executors.newVirtualThreadPerTaskExecutor()) {
      intervals.keySet().forEach(version -> readings.execute(version::read));
    }
    intervals.forEach(
        (version, interval) ->
            scheduler.scheduleAtFixedRate(version::read, Instant.now().plus(interval), interval));
  }
}
