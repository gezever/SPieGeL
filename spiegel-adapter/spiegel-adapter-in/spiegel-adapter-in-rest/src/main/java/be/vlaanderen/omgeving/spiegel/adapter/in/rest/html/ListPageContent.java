package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.List;

/**
 * A page of a list.
 *
 * @param name the resource that has the values
 * @param document the URL of its own page
 * @param property the property of which these are the values
 * @param number the number of the page
 * @param incomplete whether labels or types of the values are left out
 * @param members the values on this page
 * @param first the URL of the first page, or {@code null} if this is it
 * @param previous the URL of the page before, or {@code null}
 * @param next the URL of the page after, or {@code null}
 */
public record ListPageContent(
    Name name,
    String document,
    Name property,
    int number,
    boolean incomplete,
    List<Member> members,
    String first,
    String previous,
    String next,
    Links links) {}
