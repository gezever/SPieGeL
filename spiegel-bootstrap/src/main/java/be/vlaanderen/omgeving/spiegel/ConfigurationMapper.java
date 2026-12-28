package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.DEFAULT_PROFILE;
import static be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.SHIPPED;

import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Account;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.DataSource;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Endpoint;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.EndpointKind;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.JsonLd;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Match;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Profile;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Settings;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Tenant;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.UriTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Translates the configuration in YAML to that of the adapters. It fills in the defaults and checks
 * what the constraints on {@link SpiegelProperties} cannot: templates, and references between parts
 * of the configuration. It goes on after a violation, so that all of them are known at once.
 *
 * <p>A value that is missing while it is required is left to those constraints, and skipped here.
 */
final class ConfigurationMapper {

  /** The endpoints of a tenant that configures none (ADR 0031, decision 13). */
  private static final Map<String, Endpoint> DEFAULT_ENDPOINTS = defaultEndpoints();

  /** A host name, or an IPv6 address in brackets. */
  private static final Pattern HOST =
      Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?|\\[[0-9A-Fa-f:.]+]");

  private static final Pattern PATH_PREFIX = Pattern.compile("(/[A-Za-z0-9._~-]+)+");

  private final SpiegelProperties properties;
  private final TenantSettingsResolver settings;
  private final List<String> violations = new ArrayList<>();
  private final Map<String, Map<String, DescriptionQueries>> queriesByDataSource = new HashMap<>();

  private ConfigurationMapper(SpiegelProperties properties) {
    this.properties = properties;
    this.settings = new TenantSettingsResolver(properties.defaults());
  }

  /**
   * The configuration of the adapters.
   *
   * @param settings the settings of each tenant for the cache and the limits, by its name
   * @param nodes the number of nodes that share the limits per client
   * @param cacheSize the number of triples that the cache may hold, per node
   * @param violations what is wrong with the configuration; when there are any, the other parts are
   *     incomplete and must not be used
   */
  record Result(
      RestAdapterConfiguration rest,
      List<SparqlEndpointConfiguration> dataSources,
      Map<String, TenantSettings> settings,
      int nodes,
      long cacheSize,
      List<String> violations) {}

  static Result map(SpiegelProperties properties) {
    return new ConfigurationMapper(properties).map();
  }

  private Result map() {
    checkSettings("defaults", properties.defaults());
    List<TenantConfiguration> tenants = new ArrayList<>();
    properties.tenants().forEach((name, tenant) -> tenants.add(tenant(name, tenant)));
    checkTenantsDiffer(tenants);
    List<SparqlEndpointConfiguration> dataSources = new ArrayList<>();
    properties
        .dataSources()
        .forEach(
            (name, source) -> {
              if (!source.timeout().isPositive()) {
                violations.add("data source '" + name + "': the timeout must be longer than zero");
              }
              if (source.url() != null && !isHttp(source.url())) {
                violations.add(
                    "data source '" + name + "': '" + source.url() + "' is not an http(s) URL");
              }
              if (!source.pool().maxWait().isPositive()) {
                violations.add(
                    "data source '"
                        + name
                        + "': the max-wait of its pool must be longer than zero");
              }
              dataSources.add(
                  new SparqlEndpointConfiguration(
                      name,
                      source.url(),
                      source.timeout(),
                      pool(source),
                      credentials(name, source.credentialKey()),
                      queriesByDataSource.getOrDefault(name, Map.of())));
            });
    Map<String, SparqlEndpointConfiguration> dataSourcesByName = new HashMap<>();
    dataSources.forEach(source -> dataSourcesByName.put(source.name(), source));
    Map<String, TenantSettings> tenantSettings = new HashMap<>();
    properties
        .tenants()
        .forEach(
            (name, tenant) ->
                tenantSettings.put(
                    name,
                    settings.resolve(tenant, dataSourcesByName.get(tenant.defaultDataSource()))));
    return new Result(
        new RestAdapterConfiguration(tenants, settings.sharedMaxAge()),
        List.copyOf(dataSources),
        Map.copyOf(tenantSettings),
        properties.nodes(),
        properties.cacheSize(),
        List.copyOf(violations));
  }

  private void checkSettings(String where, Settings own) {
    Duration maxAge = own.maxAge();
    if (maxAge != null && (maxAge.isNegative() || maxAge.getNano() != 0)) {
      violations.add(where + ": the max-age must be a whole number of seconds, and not negative");
    }
    checkAtLeastOneSecond(where, "cache-lifetime", own.cacheLifetime());
    if (own.dataVersion() != null) {
      checkAtLeastOneSecond(where, "interval of the data-version", own.dataVersion().interval());
      if (own.dataVersion().query() != null && own.dataVersion().query().isBlank()) {
        violations.add(where + ": the query of the data-version must not be blank");
      }
    }
  }

  /** Also catches a number without a unit, which Spring takes for milliseconds. */
  private void checkAtLeastOneSecond(String where, String property, Duration value) {
    if (value != null && value.compareTo(Duration.ofSeconds(1)) < 0) {
      violations.add(where + ": the " + property + " must be at least 1 second");
    }
  }

  private void checkDataVersion(String where, Tenant tenant) {
    if (settings.hasDataVersion(tenant)
        && !properties.dataSources().containsKey(tenant.defaultDataSource())) {
      violations.add(
          where
              + ": the default-data-source '"
              + tenant.defaultDataSource()
              + "', where the data-version is read, is not configured");
    }
    if (tenant.dataVersion() == null) {
      return;
    }
    if (settings.dataVersionQuery(tenant) == null) {
      violations.add(where + ": the data-version needs a query");
    }
    if (tenant.defaultDataSource() == null) {
      violations.add(where + ": the data-version needs a default-data-source, where it is read");
    }
  }

  private static PoolConfiguration pool(DataSource source) {
    return new PoolConfiguration(
        source.pool().size(), source.pool().queue(), source.pool().maxWait());
  }

  private Credentials credentials(String dataSource, String key) {
    if (key == null) {
      return null;
    }
    Account account = properties.credentials().get(key);
    if (account == null) {
      violations.add(
          "data source '" + dataSource + "': there are no credentials with the key '" + key + "'");
      return null;
    }
    return account.username() == null || account.password() == null
        ? null
        : new Credentials(account.username(), account.password());
  }

  private TenantConfiguration tenant(String name, Tenant tenant) {
    String where = "tenant '" + name + "'";
    checkSettings(where, tenant);
    checkDataVersion(where, tenant);
    for (String profile : tenant.profiles().keySet()) {
      if (!DEFAULT_PROFILE.equals(profile)) {
        violations.add(
            where + ": only the profile 'default' can be set on a tenant, not '" + profile + "'");
      }
    }
    Map<String, Endpoint> configured =
        tenant.endpoints().isEmpty() ? DEFAULT_ENDPOINTS : tenant.endpoints();
    Map<String, EndpointConfiguration> endpoints = new LinkedHashMap<>();
    configured.forEach(
        (endpointName, endpoint) -> {
          EndpointConfiguration mapped = endpoint(name, tenant, endpointName, endpoint);
          if (mapped != null) {
            endpoints.put(endpointName, mapped);
          }
        });
    checkEndpointsDoNotConflict(where, endpoints);
    return new TenantConfiguration(
        name,
        base(where, tenant.base()),
        match(where, tenant.match()),
        settings.maxAge(tenant),
        settings.maxTriples(tenant),
        contexts(where, tenant.jsonLd()),
        List.copyOf(endpoints.values()));
  }

  private URI base(String where, URI base) {
    if (base == null) {
      return null;
    }
    if (!isHttp(base) || base.getRawQuery() != null || base.getRawFragment() != null) {
      violations.add(
          where + ": the base '" + base + "' is not an http(s) URL without query and fragment");
      return base;
    }
    String text = base.toString();
    return text.endsWith("/") ? URI.create(text.substring(0, text.length() - 1)) : base;
  }

  private TenantMatch match(String where, Match match) {
    if (match == null || (match.host() == null && match.pathPrefix() == null)) {
      if (match != null || properties.tenants().size() > 1) {
        violations.add(
            where + ": 'match' needs a host or a path-prefix, because requests must be told apart");
      }
      return TenantMatch.EVERYTHING;
    }
    if (match.pathPrefix() != null && !PATH_PREFIX.matcher(match.pathPrefix()).matches()) {
      violations.add(
          where
              + ": the path-prefix '"
              + match.pathPrefix()
              + "' is not a path such as '/example'");
    }
    if (match.host() != null && !HOST.matcher(match.host()).matches()) {
      violations.add(
          where + ": the host '" + match.host() + "' is not a host name without scheme and port");
    }
    return new TenantMatch(
        match.host() == null ? null : match.host().toLowerCase(Locale.ROOT), match.pathPrefix());
  }

  private void checkTenantsDiffer(List<TenantConfiguration> tenants) {
    Map<TenantMatch, String> seen = new HashMap<>();
    for (TenantConfiguration tenant : tenants) {
      String other = seen.putIfAbsent(tenant.match(), tenant.name());
      if (other != null && !tenant.match().equals(TenantMatch.EVERYTHING)) {
        violations.add(
            "tenants '" + other + "' and '" + tenant.name() + "' are matched by the same rule");
      }
    }
  }

  /** The contexts of a tenant, or {@code null} if it has none or they cannot be used. */
  private JsonLdContexts contexts(String where, JsonLd jsonLd) {
    if (jsonLd == null || jsonLd.contexts() == null || jsonLd.contexts().isBlank()) {
      return null;
    }
    String location = jsonLd.contexts();
    if (!ContextFiles.isLocation(location)) {
      violations.add(
          where
              + ": the location '"
              + location
              + "' of the contexts does not start with file: or classpath:");
      return null;
    }
    Consumer<String> inContexts =
        violation -> violations.add(where + ": the contexts in '" + location + "': " + violation);
    try {
      return JsonLdContexts.read(ContextFiles.read(location), jsonLd.version(), inContexts);
    } catch (IOException e) {
      inContexts.accept(e.getMessage());
      return null;
    }
  }

  private void checkEndpointsDoNotConflict(
      String where, Map<String, EndpointConfiguration> endpoints) {
    List<String> names = List.copyOf(endpoints.keySet());
    for (int i = 0; i < names.size(); i++) {
      for (int j = i + 1; j < names.size(); j++) {
        PathTemplate left = endpoints.get(names.get(i)).path();
        PathTemplate right = endpoints.get(names.get(j)).path();
        if (left.conflictsWith(right)) {
          violations.add(
              "%s: endpoints '%s' (%s) and '%s' (%s) can match the same path with equal precedence, with or without a format suffix"
                  .formatted(where, names.get(i), left, names.get(j), right));
        }
      }
    }
  }

  /** The endpoint for the web adapter, or {@code null} if that cannot be made. */
  private EndpointConfiguration endpoint(
      String tenantName, Tenant tenant, String name, Endpoint endpoint) {
    String where = "endpoint '" + name + "' of tenant '" + tenantName + "'";
    if (endpoint.kind() == null) {
      return null;
    }
    if (endpoint.kind() != EndpointKind.DOCUMENT && endpoint.kind() != EndpointKind.REDIRECT) {
      violations.add(
          where
              + ": the kind '"
              + endpoint.kind().name().toLowerCase(Locale.ROOT)
              + "' is not supported yet");
      return null;
    }
    String key = tenantName + "." + name;
    PathTemplate path =
        endpoint.path() == null || endpoint.path().isBlank()
            ? null
            : valid(where, () -> PathTemplate.parse(endpoint.path()));
    checkPathIsFree(where, path);
    if (endpoint.kind() == EndpointKind.REDIRECT) {
      UriTemplate location = template(where, "location", endpoint.location(), path);
      if (location != null && !location.text().matches("(\\{base})?/.*|https?://.*")) {
        violations.add(
            where
                + ": the location '"
                + location.text()
                + "' is neither a path nor an http(s) URL");
      }
      return path == null || location == null
          ? null
          : new EndpointConfiguration.Redirect(key, path, location);
    }
    UriTemplate resource = template(where, "resource", endpoint.resource(), path);
    if (resource != null && !resource.text().matches("(\\{base}|https?://[^/?#]+)/.*")) {
      violations.add(
          where
              + ": the resource '"
              + resource.text()
              + "' is not {base} or an http(s) address with a path");
    }
    Map<String, List<String>> queries = queries(tenant, endpoint);
    String defaultProfile = defaultProfile(where, endpoint, queries.keySet());
    String dataSource =
        endpoint.dataSource() != null ? endpoint.dataSource() : tenant.defaultDataSource();
    if (dataSource == null) {
      violations.add(where + ": no data-source, and the tenant has no default-data-source");
    } else if (!properties.dataSources().containsKey(dataSource)) {
      violations.add(where + ": the data source '" + dataSource + "' is not configured");
    } else {
      queriesByDataSource
          .computeIfAbsent(dataSource, any -> new HashMap<>())
          .put(key, new DescriptionQueries(queries, settings.maxTriples(tenant)));
    }
    return path == null || resource == null
        ? null
        : new EndpointConfiguration.Document(key, path, resource, defaultProfile);
  }

  private void checkPathIsFree(String where, PathTemplate path) {
    PathTemplate contexts = JsonLdContexts.PATH;
    if (path == null) {
      return;
    }
    if (path.isBelow(JsonLdContexts.FOLDER)) {
      violations.add(
          "%s: the path '%s' belongs to SPieGeL, for JSON-LD contexts".formatted(where, path));
    } else if (path.conflictsWith(contexts)) {
      violations.add(
          "%s: the path '%s' can match the same path as %s, where SPieGeL has its JSON-LD contexts"
              .formatted(where, path, contexts));
    } else if (JsonLdContexts.areHiddenBy(path)) {
      violations.add(
          "%s: the path '%s' would get requests for JSON-LD contexts, such as /context/v1.0.jsonld"
              .formatted(where, path));
    }
  }

  private static Map<String, List<String>> queries(Tenant tenant, Endpoint endpoint) {
    if (endpoint.profiles().isEmpty()) {
      Profile replacement = tenant.profiles().get(DEFAULT_PROFILE);
      return Map.of(DEFAULT_PROFILE, replacement == null ? SHIPPED : replacement.queries());
    }
    Map<String, List<String>> queries = new HashMap<>();
    endpoint.profiles().forEach((name, profile) -> queries.put(name, profile.queries()));
    return queries;
  }

  private String defaultProfile(String where, Endpoint endpoint, Set<String> profiles) {
    if (endpoint.defaultProfile() != null) {
      if (!profiles.contains(endpoint.defaultProfile())) {
        violations.add(
            where + ": it has no profile '" + endpoint.defaultProfile() + "' to be the default");
      }
      return endpoint.defaultProfile();
    }
    if (profiles.size() > 1) {
      violations.add(where + ": it has several profiles, but no default-profile");
    }
    return profiles.iterator().next();
  }

  /** A template that uses only variables of the path, or {@code null} if it is not valid. */
  private UriTemplate template(String where, String property, String text, PathTemplate path) {
    if (text == null || text.isBlank()) {
      violations.add(where + ": no " + property);
      return null;
    }
    UriTemplate template = valid(where, () -> new UriTemplate(text));
    if (template != null && path != null) {
      Set<String> unknown = new HashSet<>(template.variables());
      unknown.remove(UriTemplate.BASE);
      unknown.removeAll(path.variables());
      for (String variable : unknown) {
        violations.add(
            "%s: the variable '%s' of its %s is not in the path '%s'"
                .formatted(where, variable, property, path));
      }
      if (unknown.isEmpty() && !isUri(template, path)) {
        violations.add(
            "%s: the %s '%s' is not a URI; percent-encode what a URI does not allow"
                .formatted(where, property, text));
      }
    }
    return template;
  }

  /** Whether a template gives a URI, here with the plainest of values. */
  private static boolean isUri(UriTemplate template, PathTemplate path) {
    Map<String, String> values = new HashMap<>();
    path.variables().forEach(variable -> values.put(variable, "x"));
    try {
      String uri = template.expand(URI.create("https://x.example"), values);
      return URI.create(uri).toASCIIString().equals(uri);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private <T> T valid(String where, Supplier<T> parser) {
    try {
      return parser.get();
    } catch (IllegalArgumentException e) {
      violations.add(where + ": " + e.getMessage());
      return null;
    }
  }

  private static boolean isHttp(URI uri) {
    return uri.getHost() != null
        && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
  }

  private static Map<String, Endpoint> defaultEndpoints() {
    Map<String, Endpoint> endpoints = new LinkedHashMap<>();
    endpoints.put(
        "thing",
        new Endpoint(
            EndpointKind.REDIRECT,
            "/id/{concept}/{id}",
            "/doc/{concept}/{id}",
            null,
            null,
            null,
            null));
    endpoints.put(
        "description",
        new Endpoint(
            EndpointKind.DOCUMENT,
            "/doc/{concept}/{id}",
            null,
            "{base}/id/{concept}/{id}",
            null,
            null,
            null));
    return endpoints;
  }
}
