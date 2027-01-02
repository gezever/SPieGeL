package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.Credentials;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.application.port.out.AccessPort.AccessRules;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Story 4 of feature 011: the access levels of a data source. */
class LevelSettingsTest {

  private static final URI STORE = URI.create("http://localhost:1/sparql");

  @Test
  @DisplayName("AC-4.3 a level has an address, an account or both, and no account goes elsewhere")
  void readsLevels() throws IOException {
    var result =
        map(
            """
            internal: { credential-key: i }
                    confidential: { url: "http://localhost:2/sparql" }
                    top-secret: { credential-key: s, url: "http://localhost:3/sparql" }""");

    assertThat(result.violations()).isEmpty();
    assertThat(result.dataSources().getFirst().levels())
        .containsOnly(
            Map.entry(AccessLevel.PUBLIC, new SourceAccess(STORE, account("public"))),
            Map.entry(AccessLevel.INTERNAL, new SourceAccess(STORE, account("internal"))),
            Map.entry(
                AccessLevel.CONFIDENTIAL,
                new SourceAccess(URI.create("http://localhost:2/sparql"), null)),
            Map.entry(
                AccessLevel.TOP_SECRET,
                new SourceAccess(URI.create("http://localhost:3/sparql"), account("secret"))));
  }

  @Test
  @DisplayName("AC-4.4 every mistake in the levels is named at once")
  void namesEveryMistake() throws IOException {
    String where = "data source 'store': ";
    String known = "is not one of internal, confidential, secret, top-secret";

    assertThat(
            map("""
                public: { credential-key: i }
                        intern: { credential-key: i }
                        internal: { url: "http://localhost:1/sparql" }
                        confidential: { credential-key: missing }
                        secret: { credential-key: i, url: "ftp://localhost/x" }
                        top-secret: { credential-key: same }""")
                .violations())
        .containsExactlyInAnyOrder(
            where + "the levels: 'public' " + known,
            where + "the levels: 'intern' " + known,
            where + "the levels 'public' and 'internal' have the same address and account",
            where + "there are no credentials with the key 'missing'",
            where + "'ftp://localhost/x' of level 'secret' is not an http(s) URL",
            // Another key, but for the same account
            where + "the levels 'public' and 'top-secret' have the same address and account");
  }

  @Test
  @DisplayName("AC-1.5 an endpoint has the levels of its data source, and a redirect has none")
  void findsRulesOfEndpoint() throws IOException {
    ConfiguredAccess access = ConfiguredAccess.of(map("internal: { credential-key: i }"));

    assertThat(access.rules("example.description").available())
        .isEqualTo(Set.of(AccessLevel.PUBLIC, AccessLevel.INTERNAL));
    assertThat(access.rules("example.thing")).isEqualTo(AccessRules.PUBLIC_ONLY);
  }

  @Test
  @DisplayName("AC-3.2 another address or account of a level gives other entity tags")
  void countsForVersion() throws IOException {
    String one = version("internal: { credential-key: i }");

    assertThat(one)
        .isEqualTo(version("internal: { credential-key: again }"))
        .isNotEqualTo(version("internal: { credential-key: s }"))
        .isNotEqualTo(version("secret: { credential-key: i }"))
        .isNotEqualTo(version("internal: { credential-key: i, url: \"http://localhost:2/\" }"));
  }

  private static Credentials account(String name) {
    return new Credentials(name, "pw-" + name);
  }

  private static String version(String levels) throws IOException {
    ConfigurationMapper.Result result = map(levels);
    return ConfigurationVersion.of(result.rest().tenants().getFirst(), null, result.dataSources());
  }

  private static ConfigurationMapper.Result map(String levels) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          credentials:
            p: { username: public, password: pw-public }
            i: { username: internal, password: pw-internal }
            s: { username: secret, password: pw-secret }
            same: { username: public, password: pw-public }
            again: { username: internal, password: pw-changed }
          data-sources:
            store:
              kind: sparql
              url: http://localhost:1/sparql
              credential-key: p
              levels:
                %s
          tenants:
            example:
              base: https://data.example.org
              default-data-source: store
        """
            .formatted(levels));
  }
}
