package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.Description;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceOverloadedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;

public interface GetResourceUseCase {

  /**
   * Describes a resource: what its data source returns for the profile, with the links between the
   * resource and its document. An incomplete description also says so in its graph.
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
  Description getResourceDescription(
      UserContext userContext, SpResource spResource, Profile profile);
}
