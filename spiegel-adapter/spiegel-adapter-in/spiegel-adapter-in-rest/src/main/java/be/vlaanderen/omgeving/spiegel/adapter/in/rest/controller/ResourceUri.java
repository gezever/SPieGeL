package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

/**
 * The URI of a resource, split into the parts by which the core knows it (ADR 0031, decision 11).
 *
 * @param namespace the scheme and host
 * @param pad the path up to its last slash, which is left out
 * @param localid what follows that slash, with the query and fragment, if any
 */
record ResourceUri(String namespace, String pad, String localid) {

  /** Splits an absolute URI that has a host and a path. */
  static ResourceUri split(String uri) {
    int pathStart = uri.indexOf('/', uri.indexOf("://") + 3);
    int pathEnd = pathStart;
    while (pathEnd < uri.length() && uri.charAt(pathEnd) != '?' && uri.charAt(pathEnd) != '#') {
      pathEnd++;
    }
    int lastSlash = uri.lastIndexOf('/', pathEnd - 1);
    return new ResourceUri(
        uri.substring(0, pathStart),
        uri.substring(pathStart, lastSlash),
        uri.substring(lastSlash + 1));
  }
}
