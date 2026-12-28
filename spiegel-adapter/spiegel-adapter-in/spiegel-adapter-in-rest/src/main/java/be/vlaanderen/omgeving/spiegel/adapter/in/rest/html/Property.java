package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * A property with its values.
 *
 * @param name the property
 * @param values its values, in the order in which they are shown
 * @param list the URL of the list with all values, or {@code null} if these are all
 */
public record Property(Name name, List<Value> values, String list) {}
