package be.vlaanderen.omgeving.spiegel;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.WebAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing.EndpointHandlerMapping;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository.SparqlEndpointRepositoryFactory;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.application.service.GetResourceService;
import be.vlaanderen.omgeving.spiegel.configuration.ConfigurationMapper;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelConfiguration;
import be.vlaanderen.omgeving.spiegel.configuration.SpiegelProperties;
import jakarta.validation.Validator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.webmvc.autoconfigure.WebMvcRegistrations;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Wires the use cases, which know no framework, and the adapters into the Spring context. */
@Configuration
public class ApplicationConfig {

  @Bean
  SpiegelConfiguration spiegelConfiguration(SpiegelProperties properties, Validator validator) {
    return ConfigurationMapper.map(properties, validator);
  }

  @Bean
  WebAdapterConfiguration webAdapterConfiguration(SpiegelConfiguration configuration) {
    return configuration.web();
  }

  @Bean
  WebMvcRegistrations webMvcRegistrations() {
    return new WebMvcRegistrations() {
      @Override
      public RequestMappingHandlerMapping getRequestMappingHandlerMapping() {
        return new EndpointHandlerMapping();
      }
    };
  }

  /**
   * Lets an encoded slash or backslash in a path through as it was sent, because it can be part of
   * an identifier. Tomcat refuses it by default.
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

  @Bean
  SparqlEndpointRepositoryFactory sparqlEndpointRepositoryFactory() {
    return new SparqlEndpointRepositoryFactory();
  }

  @Bean
  ResourceRepository resourceRepository(
      SpiegelConfiguration configuration, SparqlEndpointRepositoryFactory factory) {
    Map<String, ResourceRepository> byName = new HashMap<>();
    for (SparqlEndpointConfiguration dataSource : configuration.dataSources()) {
      byName.put(dataSource.name(), factory.create(dataSource, configuration.queries()));
    }
    Map<String, ResourceRepository> byEndpoint = new HashMap<>();
    configuration.routes().forEach((key, name) -> byEndpoint.put(key, byName.get(name)));
    return new RoutingResourceRepository(byEndpoint);
  }

  @Bean
  GetResourceUseCase getResourceUseCase(ResourceRepository resourceRepository) {
    return new GetResourceService(resourceRepository);
  }
}
