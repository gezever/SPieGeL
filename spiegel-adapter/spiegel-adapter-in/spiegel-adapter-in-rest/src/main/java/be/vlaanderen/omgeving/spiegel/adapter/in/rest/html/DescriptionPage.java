package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * The page of a resource.
 *
 * @param name the resource
 * @param incomplete whether the description leaves something out
 * @param sections the other subjects of the description
 */
public record DescriptionPage(
    Name name,
    boolean incomplete,
    List<Property> properties,
    List<Section> sections,
    Links links) {}
