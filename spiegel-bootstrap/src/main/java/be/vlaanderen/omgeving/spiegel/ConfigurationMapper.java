package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.DEFAULT_PROFILE;
import static be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.SHIPPED;

import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Access;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Account;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.DataSource;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Describes;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Endpoint;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.EndpointKind;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.JsonLd;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Match;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Profile;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Settings;
import be.vlaanderen.omgeving.spiegel.SpiegelProperties.Tenant;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token.IdentityProvider;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.KeyedHash;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.LocationTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PageConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PagedProperty;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PathTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantMatch;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.UriTemplate;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Assets;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.LabelFiles;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Languages;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.LinkTarget;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Text;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.CallerQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.DescriptionQueries.Fragments;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.LargeProperty;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.PoolConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Hydra;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;

/**
 * Translates the configuration in YAML to that of the adapters. It fills in the defaults and checks
 * what the constraints on {@link SpiegelProperties} cannot: templates, and references between parts
 * of the configuration. It goes on after a violation, so that all of them are known at once.
 *
 * <p>A value that is missing while it is required is left to those constraints, and skipped here.
 */
final class ConfigurationMapper {

  /** The kinds of endpoint that are built. */
  private static final Set<EndpointKind> SUPPORTED =
      Set.of(EndpointKind.DOCUMENT, EndpointKind.REDIRECT, EndpointKind.SPARQL);

  /** The endpoints of a tenant that configures none (ADR 0031, decision 13). */
  private static final Map<String, Endpoint> DEFAULT_ENDPOINTS = defaultEndpoints();

  /** A host name, or an IPv6 address in brackets. */
  private static final Pattern HOST =
      Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?|\\[[0-9A-Fa-f:.]+]");

  private static final Pattern PATH_PREFIX = Pattern.compile("(/[A-Za-z0-9._~-]+)+");

  /** A name that never has to be encoded in a URL. Spring drops other characters from a key. */
  private static final Pattern PREFIXED_NAME =
      Pattern.compile("([A-Za-z][A-Za-z0-9-]*):([A-Za-z0-9_][A-Za-z0-9_.-]*)");

  /** An absolute IRI, without the characters that could end one in a query. */
  private static final Pattern IRI =
      Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*:[^\\x00-\\x20<>\"{}|^`\\\\]+");

  private static final int MAX_PAGE_SIZE = 1000;

  private final SpiegelProperties properties;
  private final TenantSettingsResolver settings;
  private final List<String> violations = new ArrayList<>();
  private final List<String> warnings = new ArrayList<>();
  private final Map<String, Map<String, DescriptionQueries>> queriesByDataSource = new HashMap<>();
  private final Map<String, Map<String, CallerQueries>> callersByDataSource = new HashMap<>();

  /** The shared label files, which are read once for all tenants. */
  private Graph sharedLabels;

  private ConfigurationMapper(SpiegelProperties properties) {
    this.properties = properties;
    this.settings = new TenantSettingsResolver(properties.defaults());
  }

  /**
   * The configuration of the adapters.
   *
   * @param identityProviders the identity providers by their name
   * @param levelsByRole the level that each role gives, by the name of the tenant
   * @param settings the settings of each tenant for the cache and the limits, by its name
   * @param nodes the number of nodes that share the limits per client
   * @param cacheSize the number of triples that the cache may hold, per node
   * @param violations what is wrong with the configuration; when there are any, the other parts are
   *     incomplete and must not be used
   * @param warnings what is allowed, but probably not meant
   */
  record Result(
      RestAdapterConfiguration rest,
      List<SparqlEndpointConfiguration> dataSources,
      Map<String, IdentityProvider> identityProviders,
      Map<String, Map<String, AccessLevel>> levelsByRole,
      Map<String, TenantSettings> settings,
      int nodes,
      long cacheSize,
      List<String> violations,
      List<String> warnings) {}

  static Result map(SpiegelProperties properties) {
    return new ConfigurationMapper(properties).map();
  }

  private Result map() {
    checkSettings("defaults", properties.defaults());
    sharedLabels = labels("defaults", properties.defaults());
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
              checkMaxWait(name, "pool", source.pool().maxWait());
              checkMaxWait(name, "query-pool", source.queryPool().maxWait());
              dataSources.add(
                  new SparqlEndpointConfiguration(
                      name,
                      levels(name, source),
                      source.timeout(),
                      pool(source.pool()),
                      queriesByDataSource.getOrDefault(name, Map.of()),
                      pool(source.queryPool()),
                      callersByDataSource.getOrDefault(name, Map.of())));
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
        new RestAdapterConfiguration(
            tenants, settings.sharedMaxAge(), KeyedHash.of(properties.queryLogSecret())),
        List.copyOf(dataSources),
        identityProviders(),
        levelsByRole(tenants, dataSources),
        Map.copyOf(tenantSettings),
        properties.nodes(),
        properties.cacheSize(),
        List.copyOf(violations),
        List.copyOf(warnings));
  }

  private Map<String, Map<String, AccessLevel>> levelsByRole(
      List<TenantConfiguration> tenants, List<SparqlEndpointConfiguration> dataSources) {
    Map<String, Map<String, AccessLevel>> byTenant = new HashMap<>();
    for (TenantConfiguration tenant : tenants) {
      Access access = properties.tenants().get(tenant.name()).access();
      if (access == null) {
        continue;
      }
      String where = "tenant '" + tenant.name() + "'";
      if (access.identityProvider() != null
          && !properties.identityProviders().containsKey(access.identityProvider())) {
        violations.add(
            "%s: the identity provider '%s' is not configured"
                .formatted(where, access.identityProvider()));
      }
      Map<String, AccessLevel> roles = new HashMap<>();
      access
          .roles()
          .forEach(
              (role, id) -> {
                AccessLevel level =
                    levelAbovePublic("%s: the level of role '%s'".formatted(where, role), id);
                if (level != null) {
                  roles.put(role, level);
                }
              });
      warnAboutRoles(where, roles, levels(tenant, dataSources));
      byTenant.put(tenant.name(), Map.copyOf(roles));
    }
    return Map.copyOf(byTenant);
  }

  /** The levels of all data sources that the endpoints of a tenant read from. */
  private static Set<AccessLevel> levels(
      TenantConfiguration tenant, List<SparqlEndpointConfiguration> dataSources) {
    Set<String> endpoints =
        tenant.endpoints().stream().map(EndpointConfiguration::key).collect(Collectors.toSet());
    return dataSources.stream()
        .filter(
            source ->
                !Collections.disjoint(source.queries().keySet(), endpoints)
                    || !Collections.disjoint(source.callerQueries().keySet(), endpoints))
        .flatMap(source -> source.levels().keySet().stream())
        .collect(Collectors.toSet());
  }

  private void warnAboutRoles(
      String where, Map<String, AccessLevel> roles, Set<AccessLevel> available) {
    if (roles.isEmpty()) {
      warnings.add(
          "No role gives access in %s, so a token shows no more than what is public"
              .formatted(where));
    }
    new TreeMap<>(roles)
        .forEach(
            (role, level) -> {
              if (!available.contains(level)) {
                warnings.add(
                    "In %s, role '%s' gives level '%s', which none of its data sources has. Who has this role gets a lower level"
                        .formatted(where, role, level.id()));
              }
            });
  }

  private Map<String, IdentityProvider> identityProviders() {
    Map<String, IdentityProvider> providers = new HashMap<>();
    properties
        .identityProviders()
        .forEach(
            (name, provider) -> {
              String where = "identity provider '" + name + "': ";
              if (provider.keys() != null && !isHttp(provider.keys())) {
                violations.add(where + "'" + provider.keys() + "' is not an http(s) URL");
              }
              if (provider.issuer() == null || provider.audience() == null) {
                return;
              }
              if (provider.keys() == null && !isHttpUrl(provider.issuer())) {
                violations.add(
                    "%sthe issuer '%s' is not an http(s) URL, so the address of its keys is needed"
                        .formatted(where, provider.issuer()));
              }
              if (provider.roleClaims().isEmpty()
                  || provider.roleClaims().stream().anyMatch(String::isBlank)) {
                violations.add(
                    where + "the role-claims must name at least one claim, and no blank");
              }
              providers.put(
                  name,
                  new IdentityProvider(
                      name,
                      provider.issuer(),
                      provider.audience(),
                      provider.keys(),
                      provider.roleClaims()));
            });
    return Map.copyOf(providers);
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
    checkPageSize(where + ": the page-size", own.pageSize());
    checkLanguages(where, own.languages());
    if (own.prefixes() != null) {
      own.prefixes()
          .forEach(
              (prefix, namespace) -> {
                if (!IRI.matcher(namespace).matches()) {
                  violations.add(
                      "%s: the prefix '%s' stands for '%s', which is not an IRI"
                          .formatted(where, prefix, namespace));
                }
              });
    }
  }

  private void checkPageSize(String what, Integer size) {
    if (size != null && (size < 1 || size > MAX_PAGE_SIZE)) {
      violations.add("%s must be from 1 to %d, not %d".formatted(what, MAX_PAGE_SIZE, size));
    }
  }

  private void checkLanguages(String where, List<String> languages) {
    if (languages == null) {
      return;
    }
    if (languages.isEmpty()) {
      violations.add(where + ": the languages must name at least one language");
    }
    for (String language : languages) {
      checkLanguage(where + ": the languages", language);
    }
  }

  private void checkLanguage(String where, String language) {
    if (!Languages.isTag(language)) {
      violations.add("%s: '%s' is not a language tag, such as nl".formatted(where, language));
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

  private void checkMaxWait(String dataSource, String pool, Duration maxWait) {
    if (!maxWait.isPositive()) {
      violations.add(
          "data source '%s': the max-wait of its %s must be longer than zero"
              .formatted(dataSource, pool));
    }
  }

  private static PoolConfiguration pool(SpiegelProperties.PoolSettings pool) {
    return new PoolConfiguration(pool.size(), pool.queue(), pool.maxWait());
  }

  /**
   * The address and the account of each level. What a level does not set is as for the public. Only
   * the public account never goes to another address, because that can be another store.
   */
  private Map<AccessLevel, SourceAccess> levels(String name, DataSource source) {
    String where = "data source '" + name + "'";
    Map<AccessLevel, SourceAccess> levels = new EnumMap<>(AccessLevel.class);
    levels.put(
        AccessLevel.PUBLIC,
        new SourceAccess(source.url(), credentials(name, source.credentialKey())));
    source
        .levels()
        .forEach(
            (id, own) -> {
              if (own.url() != null && !isHttp(own.url())) {
                violations.add(
                    "%s: '%s' of level '%s' is not an http(s) URL".formatted(where, own.url(), id));
              }
              Credentials credentials =
                  own.credentialKey() != null
                      ? credentials(name, own.credentialKey())
                      : own.url() == null || own.url().equals(source.url())
                          ? levels.get(AccessLevel.PUBLIC).credentials()
                          : null;
              AccessLevel level = levelAbovePublic(where + ": the levels", id);
              // An account that does not exist is named already, and says nothing about the others
              if (level != null && (own.credentialKey() == null || credentials != null)) {
                levels.put(
                    level,
                    new SourceAccess(own.url() == null ? source.url() : own.url(), credentials));
              }
            });
    checkLevelsDiffer(where, levels);
    return levels;
  }

  /** Two levels that read the same would mean that one of them shows too much or too little. */
  private void checkLevelsDiffer(String where, Map<AccessLevel, SourceAccess> levels) {
    Map<List<Object>, AccessLevel> seen = new HashMap<>();
    levels.forEach(
        (level, access) -> {
          String account = access.credentials() == null ? "" : access.credentials().username();
          AccessLevel other = seen.putIfAbsent(Arrays.asList(access.url(), account), level);
          if (other != null) {
            violations.add(
                "%s: the levels '%s' and '%s' have the same address and account"
                    .formatted(where, other.id(), level.id()));
          }
        });
  }

  /** The level with a name, or {@code null} if there is none above public with that name. */
  private AccessLevel levelAbovePublic(String where, String id) {
    AccessLevel level = AccessLevel.find(id).orElse(null);
    if (level == null || level == AccessLevel.PUBLIC) {
      violations.add(
          "%s: '%s' is not one of %s"
              .formatted(
                  where,
                  id,
                  Arrays.stream(AccessLevel.values())
                      .skip(1)
                      .map(AccessLevel::id)
                      .collect(Collectors.joining(", "))));
      return null;
    }
    return level;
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
    JsonLdContexts contexts = contexts(where, tenant.jsonLd());
    checkPrefixes(where, tenant, contexts);
    List<LargeProperty> large = largeProperties(where, tenant, settings.largeProperties(tenant));
    Map<String, Endpoint> configured =
        tenant.endpoints().isEmpty() ? DEFAULT_ENDPOINTS : tenant.endpoints();
    Map<String, EndpointConfiguration> endpoints = new LinkedHashMap<>();
    configured.forEach(
        (endpointName, endpoint) -> {
          EndpointConfiguration mapped = endpoint(name, tenant, endpointName, endpoint, large);
          if (mapped != null) {
            endpoints.put(endpointName, mapped);
          }
        });
    checkEndpointsDoNotConflict(where, endpoints);
    checkTermsForLists(where, contexts, endpoints.values());
    URI base = address(where, "base", tenant.base());
    if (base != null && isHttp(base)) {
      checkHtmlIsElsewhere(where, base, endpoints);
    }
    return new TenantConfiguration(
        name,
        base,
        match(where, tenant.match()),
        settings.maxAge(tenant),
        settings.maxTriples(tenant),
        contexts,
        tenant.access() == null ? null : tenant.access().identityProvider(),
        pages(where, tenant, base, contexts),
        List.copyOf(endpoints.values()));
  }

  private PageConfiguration pages(String where, Tenant tenant, URI base, JsonLdContexts contexts) {
    List<Text> names = new ArrayList<>();
    if (tenant.name() != null) {
      tenant
          .name()
          .forEach(
              (language, name) -> {
                if (!language.isEmpty()) {
                  checkLanguage(where + ": the name", language);
                }
                if (name.isBlank()) {
                  violations.add(where + ": the name must not be blank");
                }
                names.add(new Text(name, language.isEmpty() ? null : language));
              });
    }
    if (names.isEmpty()) {
      names.add(new Text(base == null ? "" : String.valueOf(base.getHost()), null));
    }
    Languages languages = new Languages(settings.languages(tenant));
    // Those of the configuration win
    Map<String, String> prefixes = new HashMap<>();
    if (contexts != null) {
      prefixes.putAll(contexts.current().prefixes());
    }
    prefixes.putAll(settings.prefixes(tenant));
    List<Graph> labels = List.of(labels(where, tenant), sharedLabels);
    URI dataBase = dataBase(where, tenant.dataBase());
    LinkTarget links =
        dataBase == null || base == null
            ? LinkTarget.UNCHANGED
            : new LinkTarget(dataBase.toString(), base.toString());
    return new PageConfiguration(
        names,
        languages,
        prefixes,
        labels,
        links,
        ConfigurationVersion.ofPages(names, languages, prefixes, labels, links));
  }

  /** Reads the label files of a tenant or the shared ones. Without a setting, there are none. */
  private Graph labels(String where, Settings own) {
    if (own.labels() == null) {
      return LabelFiles.NONE;
    }
    String what = where + ": the labels in '" + own.labels() + "': ";
    if (!ConfigurationFolder.isLocation(own.labels())) {
      violations.add(what + "the location does not start with file: or classpath:");
      return LabelFiles.NONE;
    }
    try {
      return LabelFiles.read(
          ConfigurationFolder.read(own.labels()), violation -> violations.add(what + violation));
    } catch (IOException e) {
      violations.add(what + e.getMessage());
      return LabelFiles.NONE;
    }
  }

  /** The start of public URLs or of IRIs in the data, without a slash at the end. */
  private URI address(String where, String setting, URI address) {
    if (address == null) {
      return null;
    }
    if (!isHttp(address) || address.getRawQuery() != null || address.getRawFragment() != null) {
      violations.add(
          where
              + ": the "
              + setting
              + " '"
              + address
              + "' is not an http(s) URL without query and fragment");
      return address;
    }
    String text = address.toString();
    return text.endsWith("/") ? URI.create(text.substring(0, text.length() - 1)) : address;
  }

  /**
   * As for the base, but it has to be written as in the data. Another way to write the same address
   * would match nothing there, and nobody would see why.
   */
  private URI dataBase(String where, URI configured) {
    URI dataBase = address(where, "data-base", configured);
    if (dataBase == null || !isHttp(dataBase)) {
      return dataBase;
    }
    String scheme = dataBase.getScheme().toLowerCase(Locale.ROOT);
    boolean usualPort = dataBase.getPort() == (scheme.equals("https") ? 443 : 80);
    String usual =
        scheme
            + "://"
            + dataBase.getHost().toLowerCase(Locale.ROOT)
            + (dataBase.getPort() < 0 || usualPort ? "" : ":" + dataBase.getPort())
            + dataBase.getRawPath();
    if (dataBase.getRawQuery() == null
        && dataBase.getRawFragment() == null
        && !usual.equals(dataBase.toString())) {
      violations.add(
          where
              + ": the data-base '"
              + configured
              + "' is compared with the data letter by letter: write '"
              + usual
              + "'");
    }
    return dataBase;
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
    if (!ConfigurationFolder.isLocation(location)) {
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
      return JsonLdContexts.read(ConfigurationFolder.read(location), jsonLd.version(), inContexts);
    } catch (IOException e) {
      inContexts.accept(e.getMessage());
      return null;
    }
  }

  /** One name for two namespaces would confuse who sees both, in URLs and in JSON-LD. */
  private void checkPrefixes(String where, Tenant tenant, JsonLdContexts contexts) {
    if (contexts == null) {
      return;
    }
    settings
        .prefixes(tenant)
        .forEach(
            (prefix, namespace) -> {
              String other = contexts.current().prefixes().get(prefix);
              if (other != null && !other.equals(namespace)) {
                violations.add(
                    "%s: the prefix '%s' stands for '%s', but for '%s' in the JSON-LD context"
                        .formatted(where, prefix, namespace, other));
              }
            });
  }

  private void checkTermsForLists(
      String where, JsonLdContexts contexts, Collection<EndpointConfiguration> endpoints) {
    boolean hasLists =
        endpoints.stream()
            .anyMatch(
                endpoint ->
                    endpoint instanceof EndpointConfiguration.Document document
                        && !document.largeProperties().isEmpty());
    if (contexts == null || !hasLists) {
      return;
    }
    List<String> missing = contexts.current().missing(Hydra.CLASSES, Hydra.PROPERTIES);
    if (!missing.isEmpty()) {
      warnings.add(
          "The JSON-LD context of %s has no names for these terms of lists: %s"
              .formatted(
                  where,
                  missing.stream()
                      .map(iri -> iri.replace(Hydra.NAMESPACE, Hydra.PREFIX + ":"))
                      .collect(Collectors.joining(", "))));
    }
  }

  /** Finds what the names of large properties stand for, and leaves out the ones that are wrong. */
  private List<LargeProperty> largeProperties(
      String where, Tenant tenant, List<SpiegelProperties.LargeProperty> configured) {
    Map<String, String> prefixes = settings.prefixes(tenant);
    Map<String, String> names = new HashMap<>();
    List<LargeProperty> properties = new ArrayList<>();
    for (SpiegelProperties.LargeProperty property : configured) {
      String name = property.property();
      if (name == null || name.isBlank()) {
        continue;
      }
      Matcher parts = PREFIXED_NAME.matcher(name);
      if (!parts.matches()) {
        violations.add(
            "%s: the large property '%s' is not a prefixed name, of letters, digits, '_', '-' and '.'"
                .formatted(where, name));
        continue;
      }
      String namespace = prefixes.get(parts.group(1));
      if (namespace == null) {
        violations.add(
            "%s: the prefix of the large property '%s' is not configured".formatted(where, name));
        continue;
      }
      String other = names.putIfAbsent(namespace + parts.group(2), name);
      if (other != null) {
        violations.add(
            "%s: '%s' and '%s' are the same large property".formatted(where, other, name));
        continue;
      }
      String what = "%s: the page-size of the large property '%s'".formatted(where, name);
      checkPageSize(what, property.pageSize());
      int size = property.pageSize() != null ? property.pageSize() : settings.pageSize(tenant);
      if (size >= settings.maxTriples(tenant)) {
        violations.add(
            "%s must be less than max-triples, which is %d"
                .formatted(what, settings.maxTriples(tenant)));
      }
      properties.add(new LargeProperty(parts.group(1), namespace, parts.group(2), size));
    }
    return properties;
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
      String tenantName,
      Tenant tenant,
      String name,
      Endpoint endpoint,
      List<LargeProperty> largeOfTenant) {
    String where = "endpoint '" + name + "' of tenant '" + tenantName + "'";
    if (endpoint.kind() == null) {
      return null;
    }
    if (!SUPPORTED.contains(endpoint.kind())) {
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
      if (endpoint.html() != null) {
        violations.add(where + ": a redirect endpoint has no html");
      }
      if (endpoint.describes() != null) {
        violations.add(where + ": a redirect endpoint has no describes");
      }
      UriTemplate template = template(where, "location", endpoint.location(), path, Set.of());
      LocationTemplate location =
          template == null ? null : valid(where, () -> LocationTemplate.of(template));
      return path == null || location == null
          ? null
          : new EndpointConfiguration.Redirect(key, path, location);
    }
    if (endpoint.kind() == EndpointKind.SPARQL) {
      return sparql(where, tenant, key, endpoint, path);
    }
    UriTemplate resource = template(where, "resource", endpoint.resource(), path, Set.of());
    if (resource != null && !resource.text().matches("(\\{base}|https?://[^/?#]+)/.*")) {
      violations.add(
          where
              + ": the resource '"
              + resource.text()
              + "' is not {base} or an http(s) address with a path");
    }
    LocationTemplate html = html(where, endpoint, path);
    List<LargeProperty> large =
        endpoint.largeProperties() == null
            ? largeOfTenant
            : largeProperties(where, tenant, endpoint.largeProperties());
    Map<String, List<String>> queries = queries(tenant, endpoint);
    boolean shipped =
        endpoint.profiles().isEmpty() && !tenant.profiles().containsKey(DEFAULT_PROFILE);
    String defaultProfile = defaultProfile(where, endpoint, queries.keySet());
    String dataSource = dataSource(where, tenant, endpoint);
    if (dataSource != null) {
      queriesByDataSource
          .computeIfAbsent(dataSource, any -> new HashMap<>())
          .put(
              key,
              new DescriptionQueries(
                  queries, shipped, fragments(endpoint), settings.maxTriples(tenant), large));
    }
    return path == null || resource == null
        ? null
        : new EndpointConfiguration.Document(
            key,
            path,
            resource,
            endpoint.describes() == Describes.DOCUMENT_AND_FRAGMENTS,
            html,
            defaultProfile,
            large.stream()
                .map(property -> new PagedProperty(property.name(), property.iri()))
                .toList());
  }

  /** Where the page of a resource is, or {@code null} if SPieGeL has it or it is not valid. */
  private LocationTemplate html(String where, Endpoint endpoint, PathTemplate path) {
    if (endpoint.html() == null) {
      return null;
    }
    if (path != null && path.variables().contains(LocationTemplate.RESOURCE)) {
      violations.add(
          "%s: with an html, the path '%s' cannot have a variable called '%s'"
              .formatted(where, path, LocationTemplate.RESOURCE));
      return null;
    }
    UriTemplate template =
        template(where, "html", endpoint.html(), path, Set.of(LocationTemplate.RESOURCE));
    if (template == null) {
      return null;
    }
    if (template.text().startsWith("/")) {
      violations.add(
          "%s: the html '%s' does not start with {base} or an http(s) address"
              .formatted(where, template.text()));
      return null;
    }
    LocationTemplate html = valid(where, () -> LocationTemplate.of(template));
    if (html != null && html.variablesInHost().contains(LocationTemplate.RESOURCE)) {
      violations.add(
          "%s: the html '%s' has {%s} in its host"
              .formatted(where, html, LocationTemplate.RESOURCE));
      return null;
    }
    return html;
  }

  /** A browser could go round in circles, or not find the other application behind an endpoint. */
  private void checkHtmlIsElsewhere(
      String where, URI base, Map<String, EndpointConfiguration> endpoints) {
    endpoints.forEach(
        (name, endpoint) -> {
          if (!(endpoint instanceof EndpointConfiguration.Document document)
              || document.html() == null) {
            return;
          }
          Map.of(
                  JsonLdContexts.FOLDER, "JSON-LD contexts",
                  Assets.FOLDER, "the files of its pages")
              .forEach(
                  (folder, what) -> {
                    if (document.html().isBelow(base, document.path(), folder)) {
                      violations.add(
                          "%s: the html '%s' of endpoint '%s' leads to a path that belongs to SPieGeL, for %s"
                              .formatted(where, document.html(), name, what));
                    }
                  });
          endpoints.forEach(
              (otherName, other) -> {
                boolean withSuffix = !(other instanceof EndpointConfiguration.Sparql);
                if (document.html().canLeadTo(base, document.path(), other.path(), withSuffix)) {
                  violations.add(
                      "%s: the html '%s' of endpoint '%s' can lead to endpoint '%s' (%s) of the same domain"
                          .formatted(where, document.html(), name, otherName, other.path()));
                }
              });
        });
  }

  /** The name of the data source of an endpoint, or {@code null} if it has none that exists. */
  private String dataSource(String where, Tenant tenant, Endpoint endpoint) {
    String dataSource =
        endpoint.dataSource() != null ? endpoint.dataSource() : tenant.defaultDataSource();
    if (dataSource == null) {
      violations.add(where + ": no data-source, and the tenant has no default-data-source");
      return null;
    }
    if (!properties.dataSources().containsKey(dataSource)) {
      violations.add(where + ": the data source '" + dataSource + "' is not configured");
      return null;
    }
    return dataSource;
  }

  private EndpointConfiguration sparql(
      String where, Tenant tenant, String key, Endpoint endpoint, PathTemplate path) {
    Map<String, Boolean> others = new LinkedHashMap<>();
    others.put("location", endpoint.location() != null);
    others.put("resource", endpoint.resource() != null);
    others.put("describes", endpoint.describes() != null);
    others.put("html", endpoint.html() != null);
    others.put("default-profile", endpoint.defaultProfile() != null);
    others.put("profiles", !endpoint.profiles().isEmpty());
    others.put("large-properties", endpoint.largeProperties() != null);
    others.forEach(
        (setting, isSet) -> {
          if (isSet) {
            violations.add("%s: a SPARQL endpoint has no %s".formatted(where, setting));
          }
        });
    if (path != null && !path.variables().isEmpty()) {
      violations.add("%s: the path '%s' has a variable".formatted(where, path));
    }
    String dataSource = dataSource(where, tenant, endpoint);
    if (dataSource != null) {
      callersByDataSource
          .computeIfAbsent(dataSource, any -> new HashMap<>())
          .put(key, new CallerQueries(settings.prefixes(tenant), settings.maxResults(tenant)));
    }
    return path == null
        ? null
        : new EndpointConfiguration.Sparql(
            key,
            path,
            settings.maxConcurrent(tenant),
            settings.maxResults(tenant),
            settings.prefixes(tenant));
  }

  private void checkPathIsFree(String where, PathTemplate path) {
    if (path == null) {
      return;
    }
    checkPathIsFree(where, path, JsonLdContexts.FOLDER, JsonLdContexts.PATH, "JSON-LD contexts");
    checkPathIsFree(where, path, Assets.FOLDER, Assets.PATH, "the files of its pages");
    if (!path.isBelow(JsonLdContexts.FOLDER)
        && !path.conflictsWith(JsonLdContexts.PATH)
        && JsonLdContexts.areHiddenBy(path)) {
      violations.add(
          "%s: the path '%s' would get requests for JSON-LD contexts, such as /context/v1.0.jsonld"
              .formatted(where, path));
    }
  }

  /** Whether an endpoint leaves alone what SPieGeL has for itself, below a first segment. */
  private void checkPathIsFree(
      String where, PathTemplate path, String folder, PathTemplate own, String what) {
    if (path.isBelow(folder)) {
      violations.add("%s: the path '%s' belongs to SPieGeL, for %s".formatted(where, path, what));
    } else if (path.conflictsWith(own)) {
      violations.add(
          "%s: the path '%s' can match the same path as %s, where SPieGeL has %s"
              .formatted(where, path, own, what));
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

  private static Fragments fragments(Endpoint endpoint) {
    if (endpoint.describes() != Describes.DOCUMENT_AND_FRAGMENTS) {
      return Fragments.NONE;
    }
    // The default query of a tenant describes one resource. Without SPieGeL's own query for the
    // terms, these would be missing, and nothing would say so
    return endpoint.profiles().isEmpty() ? Fragments.DEFAULT_QUERY : Fragments.OWN_QUERIES;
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

  /**
   * A template that uses only variables of the path, or {@code null} if it is not valid.
   *
   * @param others the names of placeholders that it can also have, next to the base
   */
  private UriTemplate template(
      String where, String property, String text, PathTemplate path, Set<String> others) {
    if (text == null || text.isBlank()) {
      violations.add(where + ": no " + property);
      return null;
    }
    UriTemplate template = valid(where, () -> new UriTemplate(text));
    if (template != null && path != null) {
      Set<String> unknown = new HashSet<>(template.variables());
      unknown.remove(UriTemplate.BASE);
      unknown.removeAll(path.variables());
      unknown.removeAll(others);
      for (String variable : unknown) {
        violations.add(
            "%s: the variable '%s' of its %s is not in the path '%s'"
                .formatted(where, variable, property, path));
      }
      if (unknown.isEmpty() && !isUri(template)) {
        violations.add(
            "%s: the %s '%s' is not a URI; percent-encode what a URI does not allow"
                .formatted(where, property, text));
      }
    }
    return template;
  }

  /** Whether a template gives a URI, here with the plainest of values. */
  private static boolean isUri(UriTemplate template) {
    Map<String, String> values = new HashMap<>();
    template.variables().forEach(variable -> values.put(variable, "x"));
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

  private static boolean isHttpUrl(String text) {
    try {
      return isHttp(new URI(text));
    } catch (URISyntaxException e) {
      return false;
    }
  }

  private static boolean isHttp(URI uri) {
    return uri.getHost() != null
        && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
  }

  /**
   * The endpoints of a tenant that configures none. A SPARQL endpoint is not among them, because it
   * opens all that the account of the data source can read (ADR 0031).
   */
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
            null,
            null,
            null,
            null));
    return endpoints;
  }
}
