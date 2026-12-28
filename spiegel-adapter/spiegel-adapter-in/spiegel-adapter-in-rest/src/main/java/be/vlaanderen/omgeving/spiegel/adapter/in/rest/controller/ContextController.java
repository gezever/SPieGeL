package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContexts;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/**
 * Serves the JSON-LD contexts of a tenant, as they are (FR-4 of feature 003). {@link
 * EndpointRegistrar} creates and registers it, also for a tenant without contexts. It is no {@link
 * EndpointController}, so these requests do not count for the limits of a client.
 */
final class ContextController {

  /** For what never changes, such as a published context (ADR 0017). */
  static final CacheControl FOR_LONG =
      CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

  private final TenantConfiguration tenant;
  private final Map<String, byte[]> files = new HashMap<>();

  ContextController(TenantConfiguration tenant) {
    this.tenant = tenant;
    if (tenant.contexts() != null) {
      tenant
          .contexts()
          .files()
          .forEach(
              (version, text) ->
                  files.put(
                      JsonLdContexts.fileName(version), text.getBytes(StandardCharsets.UTF_8)));
    }
  }

  /** The pattern to register with Spring MVC. */
  String pattern() {
    return tenant.match().pathPrefix() + JsonLdContexts.PATH;
  }

  public ResponseEntity<byte[]> context(HttpServletRequest request)
      throws HttpRequestMethodNotSupportedException {
    EndpointRoute.checkMethod(request);
    // As sent, so that every context has one URL. It is only looked up, never made into a path.
    String path = request.getRequestURI();
    String name = path.substring(path.lastIndexOf('/') + 1);
    byte[] file = files.get(name);
    if (file == null) {
      // During a roll-out, another node can already refer to a version that this one does not have
      throw new ProblemException(ProblemType.NOT_FOUND).notCacheable();
    }
    return ResponseEntity.ok()
        .contentType(Format.JSON_LD.mediaType())
        .cacheControl(FOR_LONG)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.inline().filename(name).build().toString())
        .body(file);
  }
}
