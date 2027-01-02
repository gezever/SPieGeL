package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token.IdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Story 4 of feature 011: the identity providers. */
class IdentityProviderSettingsTest {

  @Test
  @DisplayName("AC-4.6 the keys can have another address, and the roles are in 'roles' by default")
  void readsSettings() throws IOException {
    var result =
        map(
            """
            short: { issuer: "https://login.example.org", audience: example }
                full:
                  issuer: example-issuer
                  audience: example
                  keys: http://login.internal.example/keys
                  role-claims: [scope, resource_access.example.roles]""");

    assertThat(result.violations()).isEmpty();
    assertThat(result.identityProviders())
        .isEqualTo(
            Map.of(
                "short",
                new IdentityProvider(
                    "short", "https://login.example.org", "example", null, List.of("roles")),
                "full",
                new IdentityProvider(
                    "full",
                    "example-issuer",
                    "example",
                    URI.create("http://login.internal.example/keys"),
                    List.of("scope", "resource_access.example.roles"))));
  }

  @Test
  @DisplayName("AC-4.4 every mistake in an identity provider is named at once")
  void namesEveryMistake() throws IOException {
    assertThat(
            map("""
                a: { issuer: "login example", audience: x }
                    b: { issuer: "https://b.example", audience: x, keys: "file:/keys" }
                    c: { issuer: "https://c.example", audience: x, role-claims: [" "] }""")
                .violations())
        .containsExactlyInAnyOrder(
            "identity provider 'a': the issuer 'login example' is not an http(s) URL, so the"
                + " address of its keys is needed",
            "identity provider 'b': 'file:/keys' is not an http(s) URL",
            "identity provider 'c': the role-claims must name at least one claim, and no blank");
  }

  private static ConfigurationMapper.Result map(String providers) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          identity-providers:
            %s
          data-sources:
            store: { kind: sparql, url: "http://localhost:1/sparql" }
          tenants:
            example: { base: "https://data.example.org", default-data-source: store }
        """
            .formatted(providers));
  }
}
