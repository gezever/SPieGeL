package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

/**
 * A property whose values have a paged list (ADR 0015).
 *
 * @param name its prefixed name, as in the URI of the list. It needs no encoding there
 * @param iri its IRI
 */
public record PagedProperty(String name, String iri) {}
