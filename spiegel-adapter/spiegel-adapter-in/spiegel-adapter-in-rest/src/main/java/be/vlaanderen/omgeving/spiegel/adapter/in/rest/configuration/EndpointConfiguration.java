package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** An endpoint of a tenant. Each kind of endpoint has its own configuration (ADR 0031). */
public sealed interface EndpointConfiguration {

  /** Identifies the endpoint among those of all tenants. It has no meaning outside the adapters. */
  String key();

  /** The paths that the endpoint answers, without the tenant's path prefix. */
  PathTemplate path();

  /**
   * Redirects to another URL.
   *
   * @param location where to: a path on the tenant's public address, or an absolute URL
   */
  record Redirect(String key, PathTemplate path, LocationTemplate location)
      implements EndpointConfiguration {}

  /**
   * Describes a resource.
   *
   * @param resource the URI of the resource that a path describes
   * @param fragments whether a description also holds the resources whose URI is a fragment of the
   *     document, such as the terms of a vocabulary
   * @param html where another application has a page about the resource, or {@code null} if people
   *     get the page of SPieGeL
   * @param defaultProfile the profile for a request that asks for none
   * @param largeProperties the properties that have a list
   */
  record Document(
      String key,
      PathTemplate path,
      UriTemplate resource,
      boolean fragments,
      LocationTemplate html,
      String defaultProfile,
      List<PagedProperty> largeProperties)
      implements EndpointConfiguration {

    public Document {
      largeProperties = List.copyOf(largeProperties);
    }
  }

  /**
   * Answers SPARQL queries.
   *
   * @param path a path without variables
   * @param maxConcurrent the number of queries that one client may have running, per node
   * @param maxResults the highest number of rows or triples in a result
   * @param prefixes the namespaces by the prefix that a query need not declare
   */
  record Sparql(
      String key,
      PathTemplate path,
      int maxConcurrent,
      int maxResults,
      Map<String, String> prefixes)
      implements EndpointConfiguration {

    public Sparql {
      prefixes = Collections.unmodifiableMap(new TreeMap<>(prefixes));
    }
  }
}
