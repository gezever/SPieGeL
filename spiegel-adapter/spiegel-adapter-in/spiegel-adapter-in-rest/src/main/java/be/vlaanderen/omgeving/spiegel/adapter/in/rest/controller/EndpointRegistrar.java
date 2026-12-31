package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Document;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Redirect;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration.Sparql;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.RestAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Pages;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdWriter;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.TenantFinder;
import be.vlaanderen.omgeving.spiegel.application.port.in.GetResourceUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.in.RunSparqlQueryUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Registers the configured endpoints as Spring MVC routes at start-up (ADR 0031, decision 8). */
@Component
class EndpointRegistrar implements SmartInitializingSingleton {

  private static final Method REDIRECT =
      ClassUtils.getMethod(RedirectController.class, "redirect", HttpServletRequest.class);

  private static final Method DESCRIBE =
      ClassUtils.getMethod(DocumentController.class, "describe", ServletWebRequest.class);

  private static final Method QUERY =
      ClassUtils.getMethod(SparqlController.class, "query", ServletWebRequest.class);

  private static final Method CONTEXT =
      ClassUtils.getMethod(ContextController.class, "context", HttpServletRequest.class);

  private static final Method ASSET =
      ClassUtils.getMethod(AssetController.class, "asset", HttpServletRequest.class);

  private final RestAdapterConfiguration configuration;
  private final GetResourceUseCase getResource;
  private final RunSparqlQueryUseCase runQuery;
  private final RunningQueries running;
  private final Pages pages;
  private final LargeResponses largeResponses;
  private final TenantFinder tenants;
  private final RequestMappingHandlerMapping mapping;

  EndpointRegistrar(
      RestAdapterConfiguration configuration,
      GetResourceUseCase getResource,
      RunSparqlQueryUseCase runQuery,
      RunningQueries running,
      Pages pages,
      LargeResponses largeResponses,
      TenantFinder tenants,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping) {
    this.configuration = configuration;
    this.getResource = getResource;
    this.runQuery = runQuery;
    this.running = running;
    this.pages = pages;
    this.largeResponses = largeResponses;
    this.tenants = tenants;
    this.mapping = mapping;
  }

  @Override
  public void afterSingletonsInstantiated() {
    for (TenantConfiguration tenant : configuration.tenants()) {
      ContextController contexts = new ContextController(tenant);
      register(tenant, contexts.pattern(), contexts, CONTEXT);
      AssetController assets = new AssetController(tenant);
      register(tenant, assets.pattern(), assets, ASSET);
      JsonLdWriter jsonLd =
          tenant.contexts() == null ? new JsonLdWriter() : tenant.contexts().writer(tenant.base());
      GraphWriter graphs = new GraphWriter(jsonLd, tenant.maxTriples());
      for (EndpointConfiguration endpoint : tenant.endpoints()) {
        register(tenant, endpoint, graphs);
      }
    }
  }

  private void register(
      TenantConfiguration tenant, EndpointConfiguration endpoint, GraphWriter graphs) {
    switch (endpoint) {
      case Redirect redirect -> {
        for (EndpointRoute route : routes(tenant, redirect)) {
          register(
              tenant,
              route.pattern(),
              new RedirectController(route, redirect.location()),
              REDIRECT);
        }
      }
      case Document document -> {
        for (EndpointRoute route : routes(tenant, document)) {
          register(
              tenant,
              route.pattern(),
              new DocumentController(route, document, getResource, pages, largeResponses, graphs),
              DESCRIBE);
        }
      }
      case Sparql sparql -> {
        // Without routes for suffixes, because the format of a result is no part of its URL
        EndpointRoute route = new EndpointRoute(tenant, sparql.path(), null);
        register(
            tenant,
            route.pattern(),
            new SparqlController(
                route,
                sparql,
                runQuery,
                graphs,
                running,
                configuration.queryHash(),
                largeResponses),
            QUERY);
      }
    }
  }

  /**
   * Registers a route for every method, because the controller refuses the wrong ones itself.
   * Spring answers {@code OPTIONS} on its own, unless a route names it.
   */
  private void register(
      TenantConfiguration tenant, String pattern, Object controller, Method method) {
    RequestMappingInfo info =
        RequestMappingInfo.paths(pattern)
            .customCondition(new TenantCondition(tenant.name(), tenants))
            .options(mapping.getBuilderConfiguration())
            .build();
    mapping.registerMapping(info, controller, method);
    mapping.registerMapping(
        info.mutate().methods(RequestMethod.OPTIONS).build(), controller, method);
  }

  /** The route without a suffix, and one per format where Spring allows a suffix in the pattern. */
  private static List<EndpointRoute> routes(
      TenantConfiguration tenant, EndpointConfiguration endpoint) {
    List<EndpointRoute> routes = new ArrayList<>();
    routes.add(new EndpointRoute(tenant, endpoint.path(), null));
    if (!endpoint.path().endsInSeveralSegments()) {
      for (Format format : Format.values()) {
        routes.add(new EndpointRoute(tenant, endpoint.path(), format));
      }
    }
    return routes;
  }
}
