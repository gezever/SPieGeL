package be.vlaanderen.omgeving.spiegel.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.WebAdapterConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.QueryCatalogue;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import java.util.List;
import java.util.Map;

/**
 * The validated configuration, in the types of the modules that use it.
 *
 * @param web the tenants and their endpoints, for the web adapter
 * @param dataSources the data sources, for the SPARQL adapter
 * @param queries the queries per endpoint and profile, for the SPARQL adapter
 * @param routes the name of the data source of each document endpoint, by the endpoint's key
 */
public record SpiegelConfiguration(
    WebAdapterConfiguration web,
    List<SparqlEndpointConfiguration> dataSources,
    QueryCatalogue queries,
    Map<String, String> routes) {}
