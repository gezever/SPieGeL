package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.DocumentEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RedirectEndpoint;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.WebAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller.DocumentController;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller.EndpointController;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller.RedirectController;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfFormat;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Registers the configured endpoints as Spring MVC routes at start-up, with one controller per
 * endpoint (ADR 0031, decision 8).
 *
 * <p>An endpoint gets a route for its template and one for each format suffix, so that a path with
 * a suffix is ranked like the path without. {@link EndpointCondition} checks the patterns of the
 * variables. After a variable that takes the rest of the path, Spring allows nothing; that single
 * route covers the suffixes as well.
 */
@Slf4j
@Component
class EndpointRegistrar implements InitializingBean {

  private static final Method HANDLE =
      ReflectionUtils.findMethod(EndpointController.class, "handle", HttpServletRequest.class);

  private final WebAdapterConfiguration configuration;
  private final GetResourceUseCase getResource;
  private final RequestMappingHandlerMapping mapping;

  EndpointRegistrar(
      WebAdapterConfiguration configuration,
      GetResourceUseCase getResource,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping) {
    this.configuration = configuration;
    this.getResource = getResource;
    this.mapping = mapping;
  }

  @Override
  public void afterPropertiesSet() {
    TenantResolver tenants = new TenantResolver(configuration.tenants());
    for (TenantConfiguration tenant : configuration.tenants()) {
      for (EndpointConfiguration endpoint : tenant.endpoints()) {
        register(tenants, tenant, endpoint);
      }
    }
  }

  private void register(
      TenantResolver tenants, TenantConfiguration tenant, EndpointConfiguration endpoint) {
    EndpointController controller =
        switch (endpoint) {
          case DocumentEndpoint document ->
              new DocumentController(tenants, tenant, document, getResource);
          case RedirectEndpoint redirect -> new RedirectController(tenants, tenant, redirect);
        };
    RequestMappingInfo.Builder route =
        RequestMappingInfo.paths(paths(tenant.pathPrefix() + endpoint.path().route(), endpoint))
            .customCondition(new EndpointCondition(tenants, tenant, endpoint))
            .options(mapping.getBuilderConfiguration());
    mapping.registerMapping(route.build(), controller, HANDLE);
    // A route without a method answers every method except OPTIONS, which Spring keeps for itself.
    mapping.registerMapping(route.methods(RequestMethod.OPTIONS).build(), controller, HANDLE);
    log.info("Endpoint {} answers {}{}", endpoint.key(), tenant.pathPrefix(), endpoint.path());
  }

  private static String[] paths(String path, EndpointConfiguration endpoint) {
    if (endpoint.path().isMultiSegment()) {
      return new String[] {path};
    }
    return Stream.concat(
            Stream.of(path),
            Arrays.stream(RdfFormat.values()).map(format -> path + format.suffix()))
        .toArray(String[]::new);
  }
}
