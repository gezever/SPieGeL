package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.util.Optional;

/**
 * Reads resources from a data source.
 *
 * <p>Implementations are responsible for retrieving a resource's RDF description from a particular
 * backing store (e.g. a SPARQL endpoint, Virtuoso, Elasticsearch, etc.), at the access level of the
 * caller and for the requested profile. They know nothing else about the caller.
 */
public interface ResourceRepository {

  /**
   * Finds the resource description for the given resource.
   *
   * @param level the level at which to read. It is one that the data source has; for any other, an
   *     implementation fails, and does not choose another by itself
   * @param spResource the structured identifier of the resource to look up
   * @param profile the profile that determines which representation/subset of the resource is
   *     returned
   * @return the description, whose graph the caller may change, or empty if the data source does
   *     not know the resource. It is marked as incomplete if it has reached the ceiling
   * @throws SourceOverloadedException if too many queries already run on the data source
   * @throws SourceTimeoutException if the data source does not answer in time
   * @throws SourceFailedException if the data source fails in another way
   */
  Optional<Description> findByResource(AccessLevel level, SpResource spResource, Profile profile);

  /**
   * Finds a page of the values that a resource has for a large property.
   *
   * <p>The members are in the order of their IRIs, by code point. The page holds the triples that
   * link the resource to them, with their labels and types.
   *
   * @param level the level at which to read, as for a description
   * @param spResource the resource whose list it is
   * @param page the page
   * @return the page, whose graph the caller may change, or empty if it has no members. The
   *     property is among the continued ones if there is a next page. When the page has reached the
   *     ceiling, only labels and types are missing
   * @throws SourceOverloadedException if too many queries already run on the data source
   * @throws SourceTimeoutException if the data source does not answer in time
   * @throws SourceFailedException if the data source fails in another way
   */
  Optional<Description> findPage(AccessLevel level, SpResource spResource, ListPage page);
}
