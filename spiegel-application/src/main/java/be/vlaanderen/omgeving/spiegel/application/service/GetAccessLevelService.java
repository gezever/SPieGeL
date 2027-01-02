package be.vlaanderen.omgeving.spiegel.application.service;

import be.vlaanderen.omgeving.spiegel.application.port.in.GetAccessLevelUseCase;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Objects;

/**
 * Derives the level of a caller from their roles (FR-AC-02). The other services use it too, so that
 * there is one place that decides.
 *
 * <p>It is the highest level of the data source that is not above that of the caller. So it never
 * is higher than what the roles give, and the data source always has it.
 */
public class GetAccessLevelService implements GetAccessLevelUseCase {

  private final AccessPort access;

  public GetAccessLevelService(AccessPort access) {
    this.access = Objects.requireNonNull(access, "access");
  }

  @Override
  public AccessLevel getAccessLevel(UserContext userContext, String endpoint) {
    AccessRules rules = access.rules(endpoint);
    AccessLevel granted =
        AccessLevel.highestOf(
            userContext.roles().stream()
                .map(rules.levelsByRole()::get)
                .filter(Objects::nonNull)
                .toList());
    return AccessLevel.highestOf(rules.available().stream().filter(granted::permits).toList());
  }
}
