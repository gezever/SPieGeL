package be.vlaanderen.omgeving.spiegel.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The level of a caller (feature 011). */
class GetAccessLevelServiceTest {

  private static final Map<String, AccessLevel> ROLES =
      Map.of(
          "reader", AccessLevel.INTERNAL,
          "inspector", AccessLevel.SECRET);

  @ParameterizedTest(name = "roles [{0}], the data source has [{1}]: {2}")
  @CsvSource({
    // Nobody without a role
    "'', PUBLIC INTERNAL SECRET, PUBLIC",
    "unknown, PUBLIC INTERNAL SECRET, PUBLIC",
    "READER, PUBLIC INTERNAL SECRET, PUBLIC",
    "reader, PUBLIC INTERNAL SECRET, INTERNAL",
    "inspector, PUBLIC INTERNAL SECRET, SECRET",
    "reader inspector unknown, PUBLIC INTERNAL SECRET, SECRET",
    // The nearest lower level, and never a higher one
    "inspector, PUBLIC INTERNAL, INTERNAL",
    "inspector, PUBLIC INTERNAL CONFIDENTIAL TOP_SECRET, CONFIDENTIAL",
    "reader, PUBLIC SECRET, PUBLIC",
    "inspector, PUBLIC, PUBLIC"
  })
  @DisplayName("AC-1.3, AC-1.4, AC-1.5 the highest role counts, as far as the data source has it")
  void derivesLevel(String roles, String available, AccessLevel expected) {
    AccessRules rules = new AccessRules(ROLES, levels(available));

    AccessLevel level =
        new GetAccessLevelService(endpoint -> rules)
            .getAccessLevel(UserContext.of("somebody", Set.of(roles.split(" "))), "endpoint");

    assertThat(level).isEqualTo(expected);
  }

  @Test
  @DisplayName("AC-1.8 each endpoint has its own rules")
  void looksAtEndpoint() {
    var service =
        new GetAccessLevelService(
            endpoint ->
                endpoint.equals("one")
                    ? new AccessRules(ROLES, Set.of(AccessLevel.PUBLIC, AccessLevel.INTERNAL))
                    : AccessRules.PUBLIC_ONLY);
    UserContext reader = UserContext.of("somebody", Set.of("reader"));

    assertThat(service.getAccessLevel(reader, "one")).isEqualTo(AccessLevel.INTERNAL);
    assertThat(service.getAccessLevel(reader, "two")).isEqualTo(AccessLevel.PUBLIC);
  }

  @Test
  @DisplayName("There is always a public level")
  void needsPublicLevel() {
    Set<AccessLevel> without = Set.of(AccessLevel.INTERNAL);

    assertThatThrownBy(() -> new AccessRules(Map.of(), without))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Set<AccessLevel> levels(String names) {
    return Arrays.stream(names.split(" ")).map(AccessLevel::valueOf).collect(Collectors.toSet());
  }
}
