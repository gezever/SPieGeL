package be.vlaanderen.omgeving.spiegel.model;

import java.util.Map;
import java.util.Objects;

/**
 * A structured identifier of a resource published by SPieGeL.
 *
 * <p>The namespace, the path and the local identifier together are the URI of the resource, see
 * {@link #uri()}. The core knows no URI templates: an inbound adapter fills in the template of the
 * endpoint that was requested and splits the result (ADR 0031, decision 11). An outbound adapter
 * uses the endpoint's key to find its own configuration, such as the queries that describe the
 * resource.
 *
 * <p>The name {@code SpResource} avoids import conflicts with the {@code Resource} classes from
 * Spring and Jena.
 *
 * @param namespace the scheme and host of the resource's URI, such as {@code
 *     https://data.example.org}
 * @param pad the path of the URI up to its last slash, which is left out; may be empty
 * @param localid what follows the last slash of the path, with the query and fragment, if any
 * @param document the URI of the document that describes the resource
 * @param includesFragments whether the description also covers the document's hash URIs
 * @param variables the values of the variables in the endpoint's path, as they were sent; may be
 *     empty
 * @param endpoint the key of the endpoint that describes the resource. It is opaque: the core
 *     passes it on without interpreting it
 */
public record SpResource(
    String namespace,
    String pad,
    String localid,
    String document,
    boolean includesFragments,
    Map<String, String> variables,
    String endpoint) {

  public SpResource {
    Objects.requireNonNull(namespace, "namespace");
    Objects.requireNonNull(pad, "pad");
    Objects.requireNonNull(localid, "localid");
    Objects.requireNonNull(document, "document");
    Objects.requireNonNull(endpoint, "endpoint");
    variables = Map.copyOf(variables);
  }

  /** Returns the URI of the resource. */
  public String uri() {
    return namespace + pad + "/" + localid;
  }
}
