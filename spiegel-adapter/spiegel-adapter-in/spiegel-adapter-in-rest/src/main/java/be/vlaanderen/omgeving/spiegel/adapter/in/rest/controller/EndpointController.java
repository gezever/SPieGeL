package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort;

/** Answers the requests for one route of a configured endpoint. */
sealed interface EndpointController
    permits DocumentController, RedirectController, SparqlController {

  EndpointRoute route();

  /** The key of the endpoint, by which the core knows it. */
  String key();

  /** The limit under which its requests count. */
  RateLimitPort.Kind kind();
}
