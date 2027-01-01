package be.vlaanderen.omgeving.spiegel.adapter.out.virtuoso.repository;

import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.util.Optional;

/**
 * Reads resources from Virtuoso This class might extend the SparqlEndpointRepository or use the
 * jdbs support of Virtuoso.
 */
public class VirtuosoResourceRepository implements ResourceRepository {

  @Override
  public Optional<Description> findByResource(
      AccessLevel level, SpResource spResource, Profile profile) {
    return Optional.empty();
  }

  @Override
  public Optional<Description> findPage(AccessLevel level, SpResource spResource, ListPage page) {
    return Optional.empty();
  }
}
