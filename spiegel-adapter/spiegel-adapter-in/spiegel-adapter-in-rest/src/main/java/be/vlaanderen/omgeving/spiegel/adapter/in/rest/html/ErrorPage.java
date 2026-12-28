package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

/**
 * The page of an error. It has nothing of the request, and nothing of what went wrong inside
 * (AC-5.4 of feature 005).
 *
 * @param kind the name of the kind of problem, by which its texts are found
 * @param seconds after how many seconds it makes sense to try again, or {@code null} if that is not
 *     known
 * @param identifier the identifier of the request, which is also in the log
 */
public record ErrorPage(String kind, Long seconds, String identifier) {}
