package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Spring's own handler mapping, without its CORS support.
 *
 * <p>{@code RequestFilter} sets the CORS headers of every response. Without this class, Spring
 * would answer a preflight request itself, with a {@code 403} that is not a problem description.
 */
public class EndpointHandlerMapping extends RequestMappingHandlerMapping {

  @Override
  protected HandlerExecutionChain getCorsHandlerExecutionChain(
      HttpServletRequest request, HandlerExecutionChain chain, CorsConfiguration config) {
    return chain;
  }
}
