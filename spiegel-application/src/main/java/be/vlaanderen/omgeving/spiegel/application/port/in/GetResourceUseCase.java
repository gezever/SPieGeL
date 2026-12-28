package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.ListPage;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.util.Optional;

public interface GetResourceUseCase {

  /**
   * Tells which version of a description {@link #getResourceDescription} would return now, without
   * asking a data source. Whoever has that version needs nothing more.
   *
   * @return the version, or empty if only the data source can tell, or if it is known that there is
   *     no description
   */
  Optional<KnownDescription> findKnownDescription(
      UserContext userContext, SpResource spResource, Profile profile);

  /** Does the same as {@link #findKnownDescription} for {@link #getPage}. */
  Optional<KnownDescription> findKnownPage(
      UserContext userContext, SpResource spResource, ListPage page);

  /**
   * Describes a resource: what its data source returns for the profile, with the links between the
   * resource and its document, and to the lists of which it holds only the first values. An
   * incomplete description also says so in its graph.
   *
   * @param userContext the caller
   * @param spResource the resource
   * @param profile the view of the resource that is asked for
   * @return the description
   * @throws ResourceNotFoundException if the data source returns nothing about the resource
   * @throws SourceOverloadedException if too many queries already run on the data source
   * @throws SourceTimeoutException if the data source does not answer in time
   * @throws SourceFailedException if the data source fails in another way
   */
  DescribedResource getResourceDescription(
      UserContext userContext, SpResource spResource, Profile profile);

  /**
   * Gives a page of a list: its members with their labels, and the links to the other pages.
   *
   * @param userContext the caller
   * @param spResource the resource whose list it is
   * @param page the page
   * @return the page
   * @throws ResourceNotFoundException if the page has no members
   * @throws SourceOverloadedException if too many queries already run on the data source
   * @throws SourceTimeoutException if the data source does not answer in time
   * @throws SourceFailedException if the data source fails in another way
   */
  DescribedResource getPage(UserContext userContext, SpResource spResource, ListPage page);
}
