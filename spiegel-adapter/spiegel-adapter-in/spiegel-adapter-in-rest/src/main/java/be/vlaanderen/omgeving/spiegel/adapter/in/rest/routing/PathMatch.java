package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfFormat;
import java.util.Map;

/**
 * A path that matched the template of an endpoint.
 *
 * @param path the path as it was sent, without the tenant's path prefix and the format suffix
 * @param suffix the format of the suffix, or {@code null} if the path had none
 * @param variables the values of the template's variables as they were sent, still percent-encoded
 */
public record PathMatch(String path, RdfFormat suffix, Map<String, String> variables) {

  public PathMatch {
    variables = Map.copyOf(variables);
  }
}
