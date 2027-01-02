package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.time.Duration;
import java.util.List;

/**
 * What the web adapter needs to know: the tenants, and the endpoints of each.
 *
 * @param tenants the tenants that this instance serves; at least one
 * @param maxAge how long clients may use an answer that belongs to no tenant
 * @param hashes makes what stands for a caller and their queries in the log
 */
public record RestAdapterConfiguration(
    List<TenantConfiguration> tenants, Duration maxAge, KeyedHash hashes) {

  public RestAdapterConfiguration {
    tenants = List.copyOf(tenants);
  }
}
