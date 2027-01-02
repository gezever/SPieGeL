package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Story 4 of feature 011: which role gives which level in a domain. */
class AccessSettingsTest {

  @Test
  @DisplayName("FR-AC-01 each endpoint has the roles of its domain")
  void readsRoles() throws IOException {
    var result = map("{ identity-provider: login, roles: { reader: internal, boss: secret } }");

    assertThat(result.violations()).isEmpty();
    assertThat(result.warnings()).isEmpty();
    assertThat(result.rest().tenants().getFirst().hasAccess()).isTrue();
    assertThat(ConfiguredAccess.of(result).rules("example.description").levelsByRole())
        .isEqualTo(Map.of("reader", AccessLevel.INTERNAL, "boss", AccessLevel.SECRET));
    assertThat(ConfiguredAccess.of(result).rules("example.thing").levelsByRole()).isEmpty();
  }

  @Test
  @DisplayName("FR-AC-01 the name of a role is used as it is written")
  void keepsNamesOfRoles() throws IOException {
    var result =
        map(
            "{ identity-provider: login,"
                + " roles: { My_Role.x-1: internal, \"[urn:role/é]\": secret } }");

    assertThat(result.levelsByRole().get("example")).containsOnlyKeys("My_Role.x-1", "urn:role/é");
  }

  @Test
  @DisplayName("AC-4.4 every mistake in the access of a domain is named at once")
  void namesEveryMistake() throws IOException {
    String known = "is not one of internal, confidential, secret, top-secret";

    assertThat(
            map("{ identity-provider: other, roles: { a: intern, b: public, c: internal } }")
                .violations())
        .containsExactlyInAnyOrder(
            "tenant 'example': the identity provider 'other' is not configured",
            "tenant 'example': the level of role 'a': 'intern' " + known,
            "tenant 'example': the level of role 'b': 'public' " + known);
  }

  @Test
  @DisplayName("A role that can give nothing more gives a warning")
  void warnsAboutRoles() throws IOException {
    assertThat(map("{ identity-provider: login }").warnings())
        .singleElement()
        .asString()
        .contains("No role gives access in tenant 'example'");
    assertThat(map("{ identity-provider: login, roles: { a: confidential } }").warnings())
        .singleElement()
        .asString()
        .contains("role 'a' gives level 'confidential', which none of its data sources has");
  }

  private static ConfigurationMapper.Result map(String access) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          identity-providers:
            login: { issuer: "https://login.example.org", audience: example }
          credentials:
            i: { username: internal, password: pw }
            s: { username: secret, password: pw }
          data-sources:
            store:
              kind: sparql
              url: http://localhost:1/sparql
              levels: { internal: { credential-key: i }, secret: { credential-key: s } }
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
              access: %s
        """
            .formatted(access));
  }
}
