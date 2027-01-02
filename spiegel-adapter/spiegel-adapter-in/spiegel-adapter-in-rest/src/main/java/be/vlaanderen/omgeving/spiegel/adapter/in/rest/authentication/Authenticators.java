package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import java.util.Optional;

/** Knows how the callers of each tenant prove who they are. */
public interface Authenticators {

  /** Empty for a tenant where everybody is anonymous ({@link TenantConfiguration#hasAccess}). */
  Optional<Authenticator> of(TenantConfiguration tenant);
}
