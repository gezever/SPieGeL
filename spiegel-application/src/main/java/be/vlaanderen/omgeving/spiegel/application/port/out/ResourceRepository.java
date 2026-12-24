package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Optional;
import org.apache.jena.graph.Graph;

/**
 * Reads the description of a resource from a data source, such as a SPARQL endpoint.
 *
 * <p>An implementation returns the whole description or fails: it never returns a part of it.
 */
public interface ResourceRepository {

  /**
   * Finds the description of a resource.
   *
   * @param userContext the caller, on whose behalf the data source is read
   * @param spResource the resource to describe
   * @param profile the profile that determines what the description holds
   * @return the description, or empty if the data source holds nothing about the resource
   * @throws DataSourceFailedException if the data source fails or gives an unusable answer
   * @throws DataSourceTimeoutException if the data source does not answer in time
   */
  Optional<Graph> findByResource(UserContext userContext, SpResource spResource, Profile profile);
}
