package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.util.Map;
import java.util.Set;

/** Tells what is configured about access to an endpoint. The core decides what follows from it. */
public interface AccessPort {

  /**
   * The rules of an endpoint.
   *
   * @param levelsByRole the level that each role of its tenant gives. Other roles give none
   * @param available the levels that its data source has. {@link AccessLevel#PUBLIC} is always one
   */
  record AccessRules(Map<String, AccessLevel> levelsByRole, Set<AccessLevel> available) {

    /** For an endpoint that is the same for everybody. */
    public static final AccessRules PUBLIC_ONLY =
        new AccessRules(Map.of(), Set.of(AccessLevel.PUBLIC));

    public AccessRules {
      levelsByRole = Map.copyOf(levelsByRole);
      available = Set.copyOf(available);
      if (!available.contains(AccessLevel.PUBLIC)) {
        throw new IllegalArgumentException("The public level is always available");
      }
    }
  }

  /**
   * Returns the rules of an endpoint.
   *
   * @param endpoint the key of the endpoint
   */
  AccessRules rules(String endpoint);
}
