package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * A member of a list.
 *
 * @param name the member
 * @param types the names of its classes
 */
public record Member(Name name, List<Text> types) {}
