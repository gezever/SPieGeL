package be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PagedProperty;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.List;
import java.util.Map;

/** Creates the core's structured identifier of a resource from its URI. */
public final class ResourceMapper {

  private ResourceMapper() {}

  /**
   * Splits the URI of a resource as ADR 0031, decision 11, says.
   *
   * @param uri an absolute URI with a path, which the start-up check of the configuration ensures
   * @param documentUri the URI of the document that describes the resource
   * @param documentInData the URI that this document has in the data
   * @param variables the values read from the request
   * @param endpoint the key of the endpoint
   * @param largeProperties the properties of the endpoint that have a list
   */
  public static SpResource toResource(
      String uri,
      String documentUri,
      String documentInData,
      Map<String, String> variables,
      String endpoint,
      List<PagedProperty> largeProperties) {
    int pathStart = uri.indexOf('/', uri.indexOf("://") + 3);
    int pathEnd = pathStart;
    while (pathEnd < uri.length() && uri.charAt(pathEnd) != '?' && uri.charAt(pathEnd) != '#') {
      pathEnd++;
    }
    int lastSlash = uri.lastIndexOf('/', pathEnd - 1);
    return new SpResource(
        uri.substring(0, pathStart),
        uri.substring(pathStart, lastSlash),
        uri.substring(lastSlash + 1),
        documentUri,
        documentInData,
        variables,
        endpoint,
        largeProperties.stream()
            .map(property -> ListParameters.list(documentUri, property))
            .toList());
  }
}
