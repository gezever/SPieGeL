package be.vlaanderen.omgeving.spiegel;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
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
 * @param nodes the number of nodes, by which the limits per client are divided
 * @param cacheSize the number of triples that the cache may hold, per node
 * @param queryLogSecret the key of the hashes that stand for the queries of callers in the log.
 *     Like the credentials, it comes from the platform's secret store. Without it, each start makes
 *     one
 * @param defaults the settings that hold for every tenant that does not set them itself
 * @param dataSources the data sources by name, shared by all tenants
 * @param identityProviders what issues the tokens of callers, by name, shared by all tenants
 * @param credentials the accounts for the data sources, by the key that a data source names. They
 *     come from the platform's secret store, never from the file with the tenants
 * @param tenants the tenants by name
 */
@Validated
@ConfigurationProperties(prefix = "spiegel", ignoreUnknownFields = false)
public record SpiegelProperties(
    @DefaultValue("1") @Positive(message = POSITIVE) int nodes,
    @DefaultValue("500000") @Positive(message = POSITIVE) long cacheSize,
    String queryLogSecret,
    @DefaultValue @Valid Defaults defaults,
    Map<String, @Valid DataSource> dataSources,
    Map<String, @Valid IdentityProvider> identityProviders,
    Map<String, @Valid Account> credentials,
    @NotEmpty(message = "no tenant is configured") Map<String, @Valid Tenant> tenants) {

  /** Set here, because the messages of Bean Validation follow the language of the machine. */
  private static final String REQUIRED = "is required";

  private static final String POSITIVE = "must be greater than zero";

  public SpiegelProperties {
    dataSources = copy(dataSources);
    identityProviders = copy(identityProviders);
    credentials = copy(credentials);
    tenants = copy(tenants);
  }

  /** Leaves the secret out, so that it never ends up in a log. */
  @Override
  public String toString() {
    return "SpiegelProperties[tenants=" + tenants.keySet() + "]";
  }

  /**
   * The settings that a tenant and the shared defaults have in common. A value that is not set is
   * {@code null}. {@link TenantSettingsResolver} finds the value that applies.
   */
  public sealed interface Settings permits Defaults, Tenant {

    /** The ceiling: the highest number of triples of a description. */
    Integer maxTriples();

    /** The highest number of rows or triples in the result of a caller's query. */
    Integer maxResults();

    /** How long clients and caches outside SPieGeL may use a response. */
    Duration maxAge();

    /** How long a description is stored while there is no data version. */
    Duration cacheLifetime();

    /** How the data version is read. */
    DataVersion dataVersion();

    /** The limits per client. */
    RateLimits rateLimits();

    /** The number of members on a page of a list, for large properties that set none. */
    Integer pageSize();

    /** The namespaces by their prefix. Those of a tenant are added to the shared ones. */
    Map<String, String> prefixes();

    /** The properties with a paged list. An empty list is a value too: it means none. */
    List<LargeProperty> largeProperties();

    /** The languages in which pages prefer labels, the best first. */
    List<String> languages();

    /** The folder with label files. Those of a tenant are added to the shared ones. */
    String labels();
  }

  /** The settings for all tenants, under {@code spiegel.defaults}. */
  public record Defaults(
      @Positive(message = POSITIVE) Integer maxTriples,
      @Positive(message = POSITIVE) Integer maxResults,
      Duration maxAge,
      Duration cacheLifetime,
      DataVersion dataVersion,
      @Valid RateLimits rateLimits,
      Integer pageSize,
      Map<String, String> prefixes,
      List<@Valid LargeProperty> largeProperties,
      List<String> languages,
      String labels)
      implements Settings {}

  /**
   * A property that can have many values, which get a paged list (ADR 0015).
   *
   * @param property its prefixed name, which is part of the URI of the list
   * @param pageSize the number of members on a page
   */
  public record LargeProperty(@NotBlank(message = REQUIRED) String property, Integer pageSize) {}

  /**
   * How the data version is read from the tenant's default data source (ADR 0033).
   *
   * @param interval the time between two readings
   * @param query the {@code SELECT} query that returns one row with one value
   */
  public record DataVersion(Duration interval, String query) {}

  /** The limits per client, for each kind of endpoint. */
  public record RateLimits(
      @Valid RateLimit document, @Valid RateLimit redirect, @Valid SparqlRateLimit sparql) {}

  /** What the limits for all kinds of endpoint have. */
  public sealed interface Rate permits RateLimit, SparqlRateLimit {

    /** The steady number of requests per minute. */
    Integer perMinute();

    /** The number of requests that may come at once. */
    Integer burst();
  }

  /**
   * A limit on the requests of one client.
   *
   * @param perMinute the steady number of requests per minute
   * @param burst the number of requests that may come at once
   */
  public record RateLimit(
      @Positive(message = POSITIVE) Integer perMinute, @Positive(message = POSITIVE) Integer burst)
      implements Rate {}

  /**
   * A limit on the queries of one client.
   *
   * @param perMinute the steady number of requests per minute
   * @param burst the number of requests that may come at once
   * @param concurrent the number of queries that may run at the same time, per node
   */
  public record SparqlRateLimit(
      @Positive(message = POSITIVE) Integer perMinute,
      @Positive(message = POSITIVE) Integer burst,
      @Positive(message = POSITIVE) Integer concurrent)
      implements Rate {}

  /**
   * @param url the address for SPARQL 1.1 Protocol queries
   * @param timeout how long to wait for the answer to one query
   * @param credentialKey the key of the account, if the data source asks for one
   * @param levels what differs for the access levels above public, by their name. The address and
   *     the account outside it are those of the public level
   * @param pool the bounds on its use for descriptions
   * @param queryPool the bounds on its use for the queries of callers, next to {@code pool}
   */
  public record DataSource(
      @NotNull(message = REQUIRED) DataSourceKind kind,
      @NotNull(message = REQUIRED) URI url,
      @DefaultValue("10s") Duration timeout,
      String credentialKey,
      Map<String, Level> levels,
      @DefaultValue @Valid Pool pool,
      @DefaultValue @Valid QueryPool queryPool) {

    public DataSource {
      levels = copy(levels);
    }
  }

  /**
   * How one access level of a data source is read. What is not set is that of the public level.
   *
   * @param url another address
   * @param credentialKey the key of another account
   */
  public record Level(URI url, String credentialKey) {}

  /**
   * The bounds on the use of a data source, per node.
   *
   * @param size the number of queries that may run at the same time
   * @param queue the number of descriptions that may wait for a place; zero for none
   * @param maxWait how long a description may wait for a place
   */
  public record Pool(
      @DefaultValue("10") @Positive(message = POSITIVE) int size,
      @DefaultValue("50") @PositiveOrZero(message = "must not be negative") int queue,
      @DefaultValue("2s") Duration maxWait)
      implements PoolSettings {}

  /**
   * The bounds on the use of a data source for the queries of callers, per node.
   *
   * @param size the number of queries that may run at the same time
   * @param queue the number of queries that may wait for a place; zero for none
   * @param maxWait how long a query may wait for a place
   */
  public record QueryPool(
      @DefaultValue("4") @Positive(message = POSITIVE) int size,
      @DefaultValue("20") @PositiveOrZero(message = "must not be negative") int queue,
      @DefaultValue("2s") Duration maxWait)
      implements PoolSettings {}

  /** What both kinds of pool have. */
  public sealed interface PoolSettings permits Pool, QueryPool {

    int size();

    int queue();

    Duration maxWait();
  }

  /**
   * @param issuer what tokens have as their issuer
   * @param audience what tokens have as their audience, if they are meant for SPieGeL
   * @param keys the address of the public keys; that of the metadata of the issuer if there is none
   * @param roleClaims the claims with the roles. A dot leads to a claim within a claim
   */
  public record IdentityProvider(
      @NotBlank(message = REQUIRED) String issuer,
      @NotBlank(message = REQUIRED) String audience,
      URI keys,
      @DefaultValue("roles") List<String> roleClaims) {}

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
   * Its {@link Settings} are optional.
   *
   * @param name the name of the tenant on its pages; the host name of {@code base} if there is none
   * @param base the public address of the tenant
   * @param dataBase how the IRIs in the data start, if they are those of another environment. Links
   *     on pages to these IRIs then lead to {@code base}; optional
   * @param match how to recognise a request for this tenant; optional for a tenant that is alone
   * @param defaultDataSource the data source of endpoints that name none
   * @param profiles the profile {@code default}, to replace the queries that SPieGeL ships
   * @param endpoints the endpoints by name; without any, the tenant gets the default endpoints
   * @param jsonLd the contexts for JSON-LD; optional
   * @param access who sees more than what is public; without it, nobody does
   */
  public record Tenant(
      TextPerLanguage name,
      @NotNull(message = REQUIRED) URI base,
      URI dataBase,
      Match match,
      String defaultDataSource,
      Map<String, @Valid Profile> profiles,
      Map<String, @Valid Endpoint> endpoints,
      @Valid JsonLd jsonLd,
      @Valid Access access,
      @Positive(message = POSITIVE) Integer maxTriples,
      @Positive(message = POSITIVE) Integer maxResults,
      Duration maxAge,
      Duration cacheLifetime,
      DataVersion dataVersion,
      @Valid RateLimits rateLimits,
      Integer pageSize,
      Map<String, String> prefixes,
      List<@Valid LargeProperty> largeProperties,
      List<String> languages,
      String labels)
      implements Settings {

    public Tenant {
      profiles = copy(profiles);
      endpoints = copy(endpoints);
    }
  }

  /**
   * @param identityProvider the name of what issues the tokens of its callers
   * @param roles the access level that each role gives, by the name of the role
   */
  public record Access(
      @NotBlank(message = REQUIRED) String identityProvider, Map<String, String> roles) {

    public Access {
      roles = copy(roles);
    }
  }

  /**
   * The contexts that give JSON-LD its short names (ADR 0017).
   *
   * @param contexts the folder with a file for every published version, such as {@code
   *     v1.0.jsonld}; it starts with {@code file:} or {@code classpath:}
   * @param version the version to which descriptions refer; the highest if there is none
   */
  public record JsonLd(@NotBlank(message = REQUIRED) String contexts, String version) {}

  /**
   * @param host the host name in the request
   * @param pathPrefix the internal path to which the proxy forwards
   */
  public record Match(String host, String pathPrefix) {}

  /**
   * @param path the URI template of the endpoint
   * @param location for a redirect: where to
   * @param resource for a document: the URI of the resource that it describes
   * @param describes for a document: the resource alone, or also every resource whose URI is a
   *     fragment of the document
   * @param html for a document: where another application has a page about the resource; optional
   * @param dataSource for a document and for SPARQL: the data source to read from
   * @param defaultProfile for a document with several profiles: which one is the default
   * @param profiles for a document: the profiles by name
   * @param largeProperties for a document: replaces the large properties of the tenant
   */
  public record Endpoint(
      @NotNull(message = REQUIRED) EndpointKind kind,
      @NotBlank(message = REQUIRED) String path,
      String location,
      String resource,
      Describes describes,
      String html,
      String dataSource,
      String defaultProfile,
      Map<String, @Valid Profile> profiles,
      List<@Valid LargeProperty> largeProperties) {

    public Endpoint {
      profiles = copy(profiles);
    }
  }

  /** What a document endpoint describes (ADR 0031, decision 4). */
  public enum Describes {
    RESOURCE,
    DOCUMENT_AND_FRAGMENTS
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
