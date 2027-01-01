package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;

/** Tells at which level a caller is answered, for whoever has to say so about the answer. */
public interface GetAccessLevelUseCase {

  /**
   * Returns the level that all answers of an endpoint to this caller have. It is the same as the
   * one that the other use cases apply.
   *
   * @param userContext the caller
   * @param endpoint the key of the endpoint
   */
  AccessLevel getAccessLevel(UserContext userContext, String endpoint);
}
