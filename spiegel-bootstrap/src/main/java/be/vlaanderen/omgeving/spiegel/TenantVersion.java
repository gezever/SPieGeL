package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.DataVersionReader;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort.Version;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;

/**
 * The version of one tenant: that of its configuration, of SPieGeL, and of its data if that is
 * known. Without the last, its descriptions have a fixed lifetime.
 */
@Slf4j
final class TenantVersion {

  private static final Duration NO_END = ChronoUnit.FOREVER.getDuration();

  private final String tenant;
  private final String withoutData;
  private final DataVersionReader reader;
  private final ReentrantLock reading = new ReentrantLock();

  private volatile Version current;

  /** The last data version that could be read, or {@code null}. Used while reading only. */
  private String dataVersion;

  /** Whether the last reading failed. Used while reading only. */
  private boolean failing;

  /**
   * @param tenant the name of the tenant
   * @param withoutData the versions of its configuration and of SPieGeL
   * @param cacheLifetime how long a description is stored while the data version is not known
   * @param reader reads the data version, or {@code null} for a tenant without one
   */
  TenantVersion(
      String tenant, String withoutData, Duration cacheLifetime, DataVersionReader reader) {
    this.tenant = tenant;
    this.withoutData = withoutData;
    this.reader = reader;
    this.current = new Version(withoutData, cacheLifetime);
  }

  Version current() {
    return current;
  }

  /**
   * Reads the data version, unless a previous reading is still busy. If that fails, the last known
   * version stays in use. The log says so once, until it works again.
   */
  void read() {
    if (!reading.tryLock()) {
      return;
    }
    try {
      use(reader.read());
    } catch (SourceFailedException e) {
      if (!failing) {
        failing = true;
        log.atWarn()
            .addKeyValue("spiegel.tenant", tenant)
            .log(
                "The data version of tenant '{}' cannot be read, so {} is in use. {}",
                tenant,
                dataVersion == null ? "a fixed lifetime" : "the last known one",
                e.getMessage());
      }
    } finally {
      reading.unlock();
    }
  }

  private void use(String version) {
    if (failing) {
      failing = false;
      log.atInfo()
          .addKeyValue("spiegel.tenant", tenant)
          .log("The data version of tenant '{}' can be read again", tenant);
    }
    if (version.equals(dataVersion)) {
      return;
    }
    dataVersion = version;
    current = new Version(withoutData + " " + version, NO_END);
    String logged = forLog(version);
    log.atInfo()
        .addKeyValue("spiegel.tenant", tenant)
        .addKeyValue("spiegel.data_version", logged)
        .log("Tenant '{}' has data version '{}'", tenant, logged);
  }

  /** The value comes from the data, so it can be long and hold anything. */
  private static String forLog(String version) {
    String start = version.length() > 100 ? version.substring(0, 100) + "..." : version;
    return start.replaceAll("\\p{Cntrl}", "?");
  }
}
