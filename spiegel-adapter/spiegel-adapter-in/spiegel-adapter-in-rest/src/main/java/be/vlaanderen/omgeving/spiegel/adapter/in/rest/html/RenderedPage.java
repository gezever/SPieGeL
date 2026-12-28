package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

/**
 * A page in HTML.
 *
 * @param body the page, in UTF-8
 * @param complete whether it has every name that it could have. If not, no client may keep it
 */
public record RenderedPage(byte[] body, boolean complete) {}
