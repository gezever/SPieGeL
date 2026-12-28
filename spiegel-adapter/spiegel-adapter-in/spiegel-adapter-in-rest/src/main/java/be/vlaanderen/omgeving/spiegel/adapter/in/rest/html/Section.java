package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * Another subject of a description, after the resource itself.
 *
 * @param name the subject, or {@code null} for a blank node
 * @param label the label of a blank node, or {@code null} if there is none
 * @param anchor the identifier of a blank node on this page, or {@code null} for another subject
 * @param properties its properties
 */
public record Section(Name name, Text label, String anchor, List<Property> properties) {}
