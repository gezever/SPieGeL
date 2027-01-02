package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepository;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlQueryRepository;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetAccessLevelUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetLabelsUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.CachePort;
import be.vlaanderen.omgeving.spiegel.application.port.out.LabelRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.QueryRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.application.port.out.VersionPort;
import be.vlaanderen.omgeving.spiegel.application.service.GetAccessLevelService;
import be.vlaanderen.omgeving.spiegel.application.service.GetLabelsService;
import be.vlaanderen.omgeving.spiegel.application.service.GetResourceService;
import be.vlaanderen.omgeving.spiegel.application.service.RunSparqlQueryService;
import com.github.benmanes.caffeine.cache.Ticker;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Configures, instantiates, and wires the (framework-free) application services, in- and outbound
 * adapters into the Spring context.
 */
@Slf4j
@Configuration
@EnableScheduling
@ComponentScan(basePackages = {"be.vlaanderen.omgeving.spiegel"})
public class ApplicationConfig {

  /** Spring Boot finds this validator by the name of the bean. */
  @Bean(EnableConfigurationProperties.VALIDATOR_BEAN_NAME)
  @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
  static ConfigurationValidator configurationValidator(ConfigurableEnvironment environment) {
    return new ConfigurationValidator(environment);
  }

  @Bean
  ConfigurationMapper.Result adapterConfiguration(SpiegelProperties properties) {
    ConfigurationMapper.Result configuration = ConfigurationMapper.map(properties);
    configuration.warnings().forEach(log::warn);
    return configuration;
  }

  @Bean
  RestAdapterConfiguration restAdapterConfiguration(ConfigurationMapper.Result configuration) {
    return configuration.rest();
  }

  @Bean
  GetAccessLevelUseCase getAccessLevelUseCase(ConfigurationMapper.Result configuration) {
    return new GetAccessLevelService(ConfiguredAccess.of(configuration));
  }

  @Bean
  GetResourceUseCase getResourceUseCase(
      ResourceRepository resourceRepository,
      CachePort cache,
      VersionPort versions,
      GetAccessLevelUseCase levels) {
    return new GetResourceService(resourceRepository, cache, versions, levels);
  }

  @Bean
  GetLabelsUseCase getLabelsUseCase(
      LabelRepository labels, CachePort cache, VersionPort versions, GetAccessLevelUseCase levels) {
    return new GetLabelsService(labels, cache, versions, levels);
  }

  @Bean
  RunSparqlQueryUseCase runSparqlQueryUseCase(
      QueryRepository queries, GetAccessLevelUseCase levels) {
    return new RunSparqlQueryService(queries, levels);
  }

  @Bean
  CachePort cache(ConfigurationMapper.Result configuration) {
    return new InMemoryCache(configuration.cacheSize());
  }

  @Bean
  RateLimitPort rateLimits(ConfigurationMapper.Result configuration) {
    return new InMemoryRateLimit(
        configuration.settings(), configuration.nodes(), Ticker.systemTicker());
  }

  /**
   * Spring Boot's scheduler runs every task on a virtual thread of its own. The first reading is
   * part of creating the bean, so it comes before the web server accepts requests.
   */
  @Bean(initMethod = "start")
  TenantVersions versions(
      ConfigurationMapper.Result configuration,
      ObjectProvider<BuildProperties> build,
      TaskScheduler scheduler) {
    // Two builds of one snapshot differ in their time. There is none when an IDE runs SPieGeL
    String spiegelVersion =
        build.stream()
            .map(properties -> properties.getVersion() + "/" + properties.getTime())
            .findFirst()
            .orElse("development");
    return new TenantVersions(configuration, spiegelVersion, scheduler);
  }

  /** The keys are read before the first request too. */
  @Bean(initMethod = "start")
  ConfiguredAuthenticators authenticators(
      ConfigurationMapper.Result configuration, TaskScheduler scheduler) {
    return new ConfiguredAuthenticators(configuration, scheduler);
  }

  /** Like the first reading of the data versions, it comes before the first request. */
  @Bean(initMethod = "verify")
  AccountVerifier accountVerifier(ConfigurationMapper.Result configuration) {
    return new AccountVerifier(configuration.dataSources());
  }

  /** So does this. */
  @Bean(initMethod = "verify")
  ListOrderVerifier listOrderVerifier(ConfigurationMapper.Result configuration) {
    return new ListOrderVerifier(configuration.dataSources());
  }

  /**
   * Lets an encoded slash or backslash in a path through as it was sent, because it can be part of
   * an identifier. Tomcat refuses or decodes it by default.
   */
  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> encodedSlashes() {
    return factory ->
        factory.addConnectorCustomizers(
            connector -> {
              connector.setEncodedSolidusHandling("passthrough");
              connector.setEncodedReverseSolidusHandling("passthrough");
            });
  }

  /** One repository per data source, behind the one that finds it for a resource. */
  @Bean
  RoutingResourceRepository resourceRepository(ConfigurationMapper.Result configuration) {
    Map<String, SparqlEndpointRepository> byEndpoint = new HashMap<>();
    for (SparqlEndpointConfiguration dataSource : configuration.dataSources()) {
      SparqlEndpointRepository repository = new SparqlEndpointRepository(dataSource);
      dataSource.queries().keySet().forEach(endpoint -> byEndpoint.put(endpoint, repository));
    }
    return new RoutingResourceRepository(byEndpoint);
  }

  /** The same for the queries of callers. */
  @Bean
  RoutingQueryRepository queryRepository(ConfigurationMapper.Result configuration) {
    Map<String, QueryRepository> byEndpoint = new HashMap<>();
    for (SparqlEndpointConfiguration dataSource : configuration.dataSources()) {
      if (!dataSource.callerQueries().isEmpty()) {
        SparqlQueryRepository repository = new SparqlQueryRepository(dataSource);
        dataSource
            .callerQueries()
            .keySet()
            .forEach(endpoint -> byEndpoint.put(endpoint, repository));
      }
    }
    return new RoutingQueryRepository(byEndpoint);
  }
}
