package be.vlaanderen.omgeving.spiegel.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.DocumentEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RedirectEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.WebAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.UriTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.QueryCatalogue;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties.Account;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties.DataSource;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties.Endpoint;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties.Match;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties.Tenant;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import jakarta.validation.Validator;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Validates the configuration, applies the defaults, and maps it to the types of the adapters.
 *
 * <p>It collects every violation before it refuses the configuration, so that all of them can be
 * corrected at once. Queries are not checked (ADR 0011).
 */
public final class ConfigurationMapper {

  private static final String DEFAULT_PROFILE = "default";
  private static final String DOCUMENT = "document";
  private static final String REDIRECT = "redirect";

  /** The kinds of ADR 0031 that later features build. */
  private static final Set<String> LATER_KINDS = Set.of("sparql", "page", "static", "collection");

  /** The endpoints of the Flemish URI standard, for a tenant that configures none. */
  private static final Map<String, Endpoint> DEFAULT_ENDPOINTS = defaultEndpoints();

  private final SpiegelProperties properties;
  private final List<String> violations = new ArrayList<>();
  private final Map<String, Map<String, List<String>>> queries = new HashMap<>();
  private final Map<String, String> routes = new HashMap<>();

  private ConfigurationMapper(SpiegelProperties properties) {
    this.properties = properties;
  }

  /**
   * Maps the configuration.
   *
   * @throws InvalidConfigurationException if it breaks one or more rules
   */
  public static SpiegelConfiguration map(SpiegelProperties properties, Validator validator) {
    ConfigurationMapper mapper = new ConfigurationMapper(properties);
    validator.validate(properties).stream()
        .map(violation -> "spiegel." + violation.getPropertyPath() + ": " + violation.getMessage())
        .sorted()
        .forEach(mapper.violations::add);
    return mapper.map();
  }

  private SpiegelConfiguration map() {
    List<SparqlEndpointConfiguration> dataSources = new ArrayList<>();
    properties
        .dataSources()
        .forEach((name, source) -> addIfPresent(dataSources, dataSource(name, source)));
    checkMatches();
    List<TenantConfiguration> tenants = new ArrayList<>();
    properties.tenants().forEach((name, tenant) -> addIfPresent(tenants, tenant(name, tenant)));
    if (!violations.isEmpty()) {
      throw new InvalidConfigurationException(violations);
    }
    return new SpiegelConfiguration(
        new WebAdapterConfiguration(tenants),
        List.copyOf(dataSources),
        new QueryCatalogue(queries),
        Map.copyOf(routes));
  }

  private SparqlEndpointConfiguration dataSource(String name, DataSource source) {
    String where = "data source '" + name + "'";
    if (isPresent(source.kind()) && !source.kind().equals("sparql")) {
      violate(where, "the kind '" + source.kind() + "' does not exist; use 'sparql'");
    }
    if (source.url() != null && !isHttpUrl(source.url())) {
      violate(where, "the url must be an absolute http or https URL");
    }
    if (source.timeout().toMillis() <= 0) {
      violate(where, "the timeout must be longer than zero");
    }
    Account account = null;
    if (source.credentialKey() != null) {
      account = properties.credentials().get(source.credentialKey());
      if (account == null) {
        violate(where, "there are no credentials with the key '" + source.credentialKey() + "'");
      }
    }
    if (source.url() == null) {
      return null; // already reported
    }
    boolean hasCredentials =
        account != null && isPresent(account.username()) && isPresent(account.password());
    return new SparqlEndpointConfiguration(
        name,
        source.url(),
        source.timeout(),
        hasCredentials ? new Credentials(account.username(), account.password()) : null);
  }

  private void checkMatches() {
    Map<Match, String> seen = new HashMap<>();
    properties
        .tenants()
        .forEach(
            (name, tenant) -> {
              Match match = tenant.match();
              String where = "tenant '" + name + "'";
              if (match.host() != null && !match.host().matches("[A-Za-z0-9.\\-]+")) {
                violate(where, "match.host must be a host name, without a scheme or port");
              }
              if (match.pathPrefix() != null
                  && !match.pathPrefix().matches("(?:/[A-Za-z0-9\\-._~]+)+")) {
                violate(where, "match.path-prefix must start with '/', and must not end with it");
              }
              if (match.isEmpty()) {
                if (properties.tenants().size() > 1) {
                  violate(where, "a match is needed when there are several tenants");
                }
                return;
              }
              Match normalised =
                  new Match(
                      match.host() == null ? null : match.host().toLowerCase(Locale.ROOT),
                      match.pathPrefix());
              String other = seen.putIfAbsent(normalised, name);
              if (other != null) {
                violate(where, "has the same match as tenant '" + other + "'");
              }
            });
  }

  private TenantConfiguration tenant(String name, Tenant tenant) {
    String where = "tenant '" + name + "'";
    boolean baseIsValid = isPresent(tenant.base()) && isBase(tenant.base());
    if (isPresent(tenant.base()) && !baseIsValid) {
      violate(
          where,
          "the base must be an absolute http or https URL, without a trailing slash, query or"
              + " fragment");
    }
    checkDataSource(where, "default-data-source", tenant.defaultDataSource());
    for (String profile : tenant.profiles().keySet()) {
      if (!profile.equals(DEFAULT_PROFILE)) {
        violate(
            where,
            "the profile '" + profile + "' is not used; a tenant can only replace" + " 'default'");
      }
    }
    // A base that is not valid is reported once, and not again by every template that uses it.
    String base = baseIsValid ? tenant.base() : "https://base.invalid";
    Map<String, Endpoint> configured =
        tenant.endpoints().isEmpty() ? DEFAULT_ENDPOINTS : tenant.endpoints();
    Map<String, EndpointConfiguration> endpoints = new LinkedHashMap<>();
    configured.forEach(
        (endpointName, endpoint) -> {
          EndpointConfiguration mapped = endpoint(name, tenant, base, endpointName, endpoint);
          if (mapped != null) {
            endpoints.put(endpointName, mapped);
          }
        });
    checkConflicts(where, endpoints);
    String pathPrefix = tenant.match().pathPrefix();
    return new TenantConfiguration(
        name,
        base,
        tenant.match().host(),
        pathPrefix == null ? "" : pathPrefix,
        List.copyOf(endpoints.values()));
  }

  private void checkConflicts(String where, Map<String, EndpointConfiguration> endpoints) {
    List<Map.Entry<String, EndpointConfiguration>> all = List.copyOf(endpoints.entrySet());
    for (int i = 0; i < all.size(); i++) {
      for (int j = i + 1; j < all.size(); j++) {
        PathTemplate one = all.get(i).getValue().path();
        PathTemplate other = all.get(j).getValue().path();
        if (one.conflictsWith(other)) {
          violate(
              where,
              "the endpoints '%s' (%s) and '%s' (%s) can match the same path with equal precedence"
                  .formatted(all.get(i).getKey(), one, all.get(j).getKey(), other));
        }
      }
    }
  }

  private EndpointConfiguration endpoint(
      String tenantName, Tenant tenant, String base, String name, Endpoint endpoint) {
    String where = "tenant '" + tenantName + "', endpoint '" + name + "'";
    String key = tenantName + "/" + name;
    if (!isPresent(endpoint.kind())) {
      return null; // already reported
    }
    PathTemplate path =
        isPresent(endpoint.path())
            ? parse(where, "path", endpoint.path(), () -> PathTemplate.parse(endpoint.path()))
            : null;
    return switch (endpoint.kind()) {
      case DOCUMENT -> document(where, key, tenant, base, endpoint, path);
      case REDIRECT -> redirect(where, key, base, endpoint, path);
      default -> {
        violate(
            where,
            LATER_KINDS.contains(endpoint.kind())
                ? "the kind '" + endpoint.kind() + "' is not available yet"
                : "the kind '" + endpoint.kind() + "' does not exist");
        yield null;
      }
    };
  }

  private RedirectEndpoint redirect(
      String where, String key, String base, Endpoint endpoint, PathTemplate path) {
    refuse(where, REDIRECT, "resource", endpoint.resource());
    refuse(where, REDIRECT, "describes", endpoint.describes());
    refuse(where, REDIRECT, "data-source", endpoint.dataSource());
    refuse(where, REDIRECT, "default-profile", endpoint.defaultProfile());
    if (!endpoint.profiles().isEmpty()) {
      refuse(where, REDIRECT, "profiles", endpoint.profiles());
    }
    if (endpoint.status() != null && endpoint.status() != 303) {
      violate(where, "the status " + endpoint.status() + " is not available yet; use 303");
    }
    UriTemplate location = uriTemplate(where, "location", endpoint.location(), base, path);
    return path == null || location == null ? null : new RedirectEndpoint(key, path, location);
  }

  private DocumentEndpoint document(
      String where, String key, Tenant tenant, String base, Endpoint endpoint, PathTemplate path) {
    refuse(where, DOCUMENT, "location", endpoint.location());
    refuse(where, DOCUMENT, "status", endpoint.status());
    if (endpoint.describes() != null && !endpoint.describes().equals("resource")) {
      violate(where, "describes: '" + endpoint.describes() + "' is not available; use 'resource'");
    }
    UriTemplate resource = uriTemplate(where, "resource", endpoint.resource(), base, path);

    if (endpoint.dataSource() != null) {
      checkDataSource(where, "data-source", endpoint.dataSource());
      routes.put(key, endpoint.dataSource());
    } else if (tenant.defaultDataSource() != null) {
      routes.put(key, tenant.defaultDataSource());
    } else {
      violate(where, "needs a data-source, because the tenant has no default-data-source");
    }

    Map<String, List<String>> profiles = queriesPerProfile(tenant, endpoint);
    queries.put(key, profiles);
    String defaultProfile = defaultProfile(where, endpoint.defaultProfile(), profiles.keySet());
    return path == null || resource == null || defaultProfile == null
        ? null
        : new DocumentEndpoint(key, path, resource, new Profile(defaultProfile));
  }

  private static Map<String, List<String>> queriesPerProfile(Tenant tenant, Endpoint endpoint) {
    if (!endpoint.profiles().isEmpty()) {
      return endpoint.profiles().entrySet().stream()
          .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().queries()));
    }
    SpiegelProperties.Profile own = tenant.profiles().get(DEFAULT_PROFILE);
    return Map.of(DEFAULT_PROFILE, own == null ? QueryCatalogue.defaultQueries() : own.queries());
  }

  private String defaultProfile(String where, String configured, Set<String> profiles) {
    if (configured != null) {
      if (!profiles.contains(configured)) {
        violate(where, "has no profile '" + configured + "', its default-profile");
        return null;
      }
      return configured;
    }
    if (profiles.size() > 1) {
      violate(where, "has several profiles, and so needs a default-profile");
      return null;
    }
    return profiles.iterator().next();
  }

  private UriTemplate uriTemplate(
      String where, String property, String text, String base, PathTemplate path) {
    if (!isPresent(text)) {
      violate(where, "needs a " + property);
      return null;
    }
    // Without a valid path, its variables are unknown.
    return path == null
        ? null
        : parse(where, property, text, () -> UriTemplate.parse(text, base, path.variables()));
  }

  private <T> T parse(String where, String property, String text, Supplier<T> parser) {
    try {
      return parser.get();
    } catch (IllegalArgumentException e) {
      violate(where, "the " + property + " '" + text + "' " + e.getMessage());
      return null;
    }
  }

  private void checkDataSource(String where, String property, String name) {
    if (name != null && !properties.dataSources().containsKey(name)) {
      violate(where, "the " + property + " '" + name + "' is not configured");
    }
  }

  private void refuse(String where, String kind, String property, Object value) {
    if (value != null) {
      violate(where, property + " does not apply to an endpoint of the kind '" + kind + "'");
    }
  }

  private void violate(String where, String what) {
    violations.add(where + ": " + what);
  }

  private static boolean isPresent(String value) {
    return value != null && !value.isBlank();
  }

  private static boolean isHttpUrl(URI uri) {
    return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
        && uri.getHost() != null;
  }

  private static boolean isBase(String base) {
    try {
      URI uri = new URI(base);
      return isHttpUrl(uri)
          && !base.endsWith("/")
          && uri.getRawQuery() == null
          && uri.getRawFragment() == null
          && uri.getRawUserInfo() == null;
    } catch (URISyntaxException e) {
      return false;
    }
  }

  private static <T> void addIfPresent(List<T> list, T value) {
    if (value != null) {
      list.add(value);
    }
  }

  private static Map<String, Endpoint> defaultEndpoints() {
    Map<String, Endpoint> endpoints = new LinkedHashMap<>();
    endpoints.put(
        "thing",
        new Endpoint(
            REDIRECT,
            "/id/{concept}/{id}",
            "/doc/{concept}/{id}",
            null,
            null,
            null,
            null,
            null,
            Map.of()));
    endpoints.put(
        "description",
        new Endpoint(
            DOCUMENT,
            "/doc/{concept}/{id}",
            null,
            null,
            "{base}/id/{concept}/{id}",
            null,
            null,
            null,
            Map.of()));
    return endpoints;
  }
}
