package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.Description;

/**
 * The answer to a request for a description.
 *
 * @param description the description, whose graph is read-only, because other requests can be using
 *     it at the same time
 * @param version identifies the description among all descriptions of the resource with this
 *     profile; it has no other meaning
 * @param fromCache whether it was stored, so that this request has not waited for a data source
 */
public record DescribedResource(Description description, String version, boolean fromCache) {}
