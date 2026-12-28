package be.vlaanderen.omgeving.spiegel;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The configuration of the tenants and their data sources, as written in YAML (ADR 0028, ADR 0031).
 * The constraints here cover single values; {@link ConfigurationMapper} checks the rest.
 *
 * @param dataSources the data sources by name, shared by all tenants
 * @param credentials the accounts for the data sources, by the key that a data source names. They
 *     come from the platform's secret store, never from the file with the tenants
 * @param tenants the tenants by name
 */
@Validated
@ConfigurationProperties(prefix = "spiegel", ignoreUnknownFields = false)
public record SpiegelProperties(
    Map<String, @Valid DataSource> dataSources,
    Map<String, @Valid Account> credentials,
    @NotEmpty(message = "no tenant is configured") Map<String, @Valid Tenant> tenants) {

  /** Set here, because the messages of Bean Validation follow the language of the machine. */
  private static final String REQUIRED = "is required";

  public SpiegelProperties {
    dataSources = copy(dataSources);
    credentials = copy(credentials);
    tenants = copy(tenants);
  }

  /**
   * @param url the address for SPARQL 1.1 Protocol queries
   * @param timeout how long to wait for the answer to one query
   * @param credentialKey the key of the account, if the data source asks for one
   */
  public record DataSource(
      @NotNull(message = REQUIRED) DataSourceKind kind,
      @NotNull(message = REQUIRED) URI url,
      @DefaultValue("10s") Duration timeout,
      String credentialKey) {}

  /** The name and password of an account, which may only read (NFR-SEC-01). */
  public record Account(
      @NotBlank(message = REQUIRED) String username,
      @NotBlank(message = REQUIRED) String password) {

    /** Leaves the password out, so that it never ends up in a log. */
    @Override
    public String toString() {
      return "Account[username=" + username + "]";
    }
  }

  public enum DataSourceKind {
    SPARQL
  }

  /**
   * @param base the public address of the tenant
   * @param match how to recognise a request for this tenant; optional for a tenant that is alone
   * @param defaultDataSource the data source of endpoints that name none
   * @param profiles the profile {@code default}, to replace the queries that SPieGeL ships
   * @param endpoints the endpoints by name; without any, the tenant gets the default endpoints
   */
  public record Tenant(
      @NotNull(message = REQUIRED) URI base,
      Match match,
      String defaultDataSource,
      Map<String, @Valid Profile> profiles,
      Map<String, @Valid Endpoint> endpoints) {

    public Tenant {
      profiles = copy(profiles);
      endpoints = copy(endpoints);
    }
  }

  /**
   * @param host the host name in the request
   * @param pathPrefix the internal path to which the proxy forwards
   */
  public record Match(String host, String pathPrefix) {}

  /**
   * @param path the URI template of the endpoint
   * @param location for a redirect: where to
   * @param resource for a document: the URI of the resource that it describes
   * @param dataSource for a document: the data source to read from
   * @param defaultProfile for a document with several profiles: which one is the default
   * @param profiles for a document: the profiles by name
   */
  public record Endpoint(
      @NotNull(message = REQUIRED) EndpointKind kind,
      @NotBlank(message = REQUIRED) String path,
      String location,
      String resource,
      String dataSource,
      String defaultProfile,
      Map<String, @Valid Profile> profiles) {

    public Endpoint {
      profiles = copy(profiles);
    }
  }

  /** The kinds of endpoint of ADR 0031. Not all of them are built yet. */
  public enum EndpointKind {
    DOCUMENT,
    REDIRECT,
    SPARQL,
    PAGE,
    STATIC,
    COLLECTION
  }

  /**
   * @param queries the query templates that together describe a resource
   */
  public record Profile(
      @NotEmpty(message = REQUIRED) List<@NotBlank(message = REQUIRED) String> queries) {

    public Profile {
      queries = queries == null ? List.of() : List.copyOf(queries);
    }
  }

  /** Copies a map in the order in which it was written. */
  private static <T> Map<String, T> copy(Map<String, T> map) {
    return map == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(map));
  }
}
