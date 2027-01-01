package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration;

import java.net.URI;

/**
 * Where and how a level of a data source is read (ADR 0011, decision 7).
 *
 * @param url the address for SPARQL 1.1 Protocol queries
 * @param credentials the account, or {@code null} if the data source asks for none
 */
public record SourceAccess(URI url, Credentials credentials) {}
