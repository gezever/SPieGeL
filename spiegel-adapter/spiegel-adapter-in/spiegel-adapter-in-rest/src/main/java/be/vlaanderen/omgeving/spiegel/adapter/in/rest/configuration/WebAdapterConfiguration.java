package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.util.List;

/**
 * The configuration of the web adapter.
 *
 * @param tenants the tenants that SPieGeL serves
 */
public record WebAdapterConfiguration(List<TenantConfiguration> tenants) {

  public WebAdapterConfiguration {
    tenants = List.copyOf(tenants);
  }
}
