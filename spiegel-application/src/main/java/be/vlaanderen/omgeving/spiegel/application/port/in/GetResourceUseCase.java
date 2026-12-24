package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceFailedException;
import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceTimeoutException;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import be.vlaanderen.omgeving.spiegel.model.exception.ResourceNotFoundException;
import org.apache.jena.graph.Graph;

/** Describes a resource. */
public interface GetResourceUseCase {

  /**
   * Returns the description of a resource, with the links between the resource and the document
   * that describes it.
   *
   * @param userContext the caller
   * @param spResource the resource to describe
   * @param profile the profile that determines what the description holds
   * @return the description
   * @throws ResourceNotFoundException if there is no description of the resource
   * @throws DataSourceFailedException if the data source fails
   * @throws DataSourceTimeoutException if the data source does not answer in time
   */
  Graph getResourceDescription(UserContext userContext, SpResource spResource, Profile profile);
}
