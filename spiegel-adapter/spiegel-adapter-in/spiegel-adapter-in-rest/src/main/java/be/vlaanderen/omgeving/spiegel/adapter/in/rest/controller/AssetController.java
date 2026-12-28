package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Assets;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Assets.Asset;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/**
 * Serves the stylesheet and the icon of the pages of a tenant (FR-5 of feature 005). {@link
 * EndpointRegistrar} creates and registers it. Like {@link ContextController}, it does not count
 * for the limits of a client.
 */
final class AssetController {

  private final TenantConfiguration tenant;

  AssetController(TenantConfiguration tenant) {
    this.tenant = tenant;
  }

  /** The pattern to register with Spring MVC. */
  String pattern() {
    return tenant.match().pathPrefix() + Assets.PATH;
  }

  public ResponseEntity<byte[]> asset(HttpServletRequest request)
      throws HttpRequestMethodNotSupportedException {
    EndpointRoute.checkMethod(request);
    String path = request.getRequestURI();
    Asset asset = Assets.find(path.substring(path.lastIndexOf('/') + 1));
    if (asset == null) {
      // During a roll-out, a page of another node can refer to a file that this one does not have
      throw new ProblemException(ProblemType.NOT_FOUND).notCacheable();
    }
    return ResponseEntity.ok()
        .contentType(asset.type())
        .cacheControl(ContextController.FOR_LONG)
        .body(asset.content());
  }
}
