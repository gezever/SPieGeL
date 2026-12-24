package be.vlaanderen.omgeving.spiegel.configuration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The configuration of SPieGeL in YAML (ADR 0028, ADR 0031).
 *
 * <p>The constraints here cover what can be checked per value. {@link ConfigurationMapper} applies
 * them, together with everything else, so that one attempt to start names every violation. A key
 * that does not exist is refused, because a misspelt key would otherwise go unnoticed.
 *
 * @param dataSources the data sources, shared by all tenants
 * @param credentials the accounts for the data sources, by the key that a data source names. They
 *     come from the platform's secret store, never from the file with the tenants
 * @param tenants the tenants
 */
@ConfigurationProperties(prefix = "spiegel", ignoreUnknownFields = false)
public record SpiegelProperties(
    @DefaultValue Map<String, @Valid DataSource> dataSources,
    @DefaultValue Map<String, @Valid Account> credentials,
    @DefaultValue @NotEmpty(message = "at least one tenant must be configured")
        Map<String, @Valid Tenant> tenants) {

  /**
   * A data source.
   *
   * @param kind the kind of data source; only {@code sparql} exists
   * @param url the URL to which queries are sent
   * @param credentialKey the key of the account, if the data source asks for one
   * @param timeout how long the data source may take to answer a query
   */
  public record DataSource(
      @NotBlank String kind,
      @NotNull URI url,
      String credentialKey,
      @DefaultValue("10s") Duration timeout) {}

  /** The name and password of an account. */
  public record Account(@NotBlank String username, @NotBlank String password) {

    /** Leaves the password out, so that it never ends up in a log. */
    @Override
    public String toString() {
      return "Account[username=" + username + "]";
    }
  }

  /**
   * A tenant.
   *
   * @param base its public address, without a trailing slash
   * @param match which requests are for this tenant; may be left out if it is the only one
   * @param defaultDataSource the data source of the endpoints that do not name one
   * @param profiles the tenant's own queries for the profile {@code default}
   * @param endpoints the endpoints; without any, the tenant gets the default ones
   */
  public record Tenant(
      @NotBlank String base,
      @DefaultValue Match match,
      String defaultDataSource,
      @DefaultValue Map<String, @Valid Profile> profiles,
      @DefaultValue Map<String, @Valid Endpoint> endpoints) {}

  /**
   * The rule that finds the tenant of a request. If both are given, both must hold.
   *
   * @param host the host name
   * @param pathPrefix the internal path to which the reverse proxy forwards
   */
  public record Match(String host, String pathPrefix) {

    boolean isEmpty() {
      return host == null && pathPrefix == null;
    }
  }

  /**
   * An endpoint. Which values apply depends on its kind.
   *
   * @param kind the kind, such as {@code document} or {@code redirect}
   * @param path the template of its path
   * @param location of a redirect: the template of the URL to which it redirects
   * @param status of a redirect: the status; only {@code 303} for now
   * @param resource of a document: the template of the URI of the resource
   * @param describes of a document: what it describes; only {@code resource} for now
   * @param dataSource of a document: the name of its data source
   * @param defaultProfile of a document: the name of its default profile
   * @param profiles of a document: its profiles, each with its queries
   */
  public record Endpoint(
      @NotBlank String kind,
      @NotBlank String path,
      String location,
      Integer status,
      String resource,
      String describes,
      String dataSource,
      String defaultProfile,
      @DefaultValue Map<String, @Valid Profile> profiles) {}

  /**
   * A profile.
   *
   * @param queries the query templates that together make the description
   */
  public record Profile(@DefaultValue @NotEmpty List<@NotBlank String> queries) {}
}
