package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.Description;
import java.util.Optional;

/**
 * What a data source has answered about a resource.
 *
 * @param description the description, whose graph is read-only, or empty if there is nothing about
 *     the resource For a term, it holds only its labels
 * @param version identifies this answer among all answers about the resource
 */
public record CacheEntry(Optional<Description> description, String version) {}
