package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.Description;
import java.util.Optional;

/**
 * What is known of a description without asking a data source.
 *
 * @param version the version that {@link DescribedResource} would have, if there is a description
 * @param stored the description itself, or empty if it would have to be fetched
 */
public record KnownDescription(String version, Optional<Description> stored) {}
