package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PageConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.LinkTarget;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Story 8 of feature 005: configure the pages of a domain. */
class PageSettingsTest {

  private static final String LABEL =
      "<https://example.org/%s> <http://www.w3.org/2000/01/rdf-schema#label> \"%s\" .";

  @TempDir Path directory;

  @Test
  @DisplayName("AC-8.1 without settings: the host name, and Dutch before English")
  void hasDefaults() throws IOException {
    PageConfiguration pages = pages("", "");

    assertThat(pages.names()).containsExactly(new Text("data.example.org", null));
    assertThat(pages.languages().tags()).containsExactly("nl", "en");
    assertThat(pages.labels()).allMatch(labels -> labels.isEmpty());
  }

  @Test
  @DisplayName("AC-8.3 a name is one text, or one per language")
  void readsName() throws IOException {
    assertThat(pages("", "name: Example a domain").names())
        .containsExactly(new Text("Example a domain", null));
    assertThat(pages("", "name: { nl: Voorbeeld, en-GB: Example }").names())
        .containsExactly(new Text("Voorbeeld", "nl"), new Text("Example", "en-GB"));
  }

  @Test
  @DisplayName("AC-8.2 the languages of a domain replace the shared ones")
  void readsLanguages() throws IOException {
    assertThat(pages("languages: [fr, nl]", "").languages().tags()).containsExactly("fr", "nl");
    assertThat(pages("languages: [fr, nl]", "languages: [en]").languages().tags())
        .containsExactly("en");
  }

  @Test
  @DisplayName("AC-8.4 the labels of the domain come before the shared ones")
  void readsLabels() throws IOException {
    String shared = folder("shared", "x.ttl", LABEL.formatted("a", "shared"));
    String own = folder("own", "y.ttl", LABEL.formatted("a", "own"));

    assertThat(pages("labels: '%s'".formatted(shared), "labels: '%s'".formatted(own)).labels())
        .extracting(
            labels -> labels.stream().toList().getFirst().getObject().getLiteralLexicalForm())
        .containsExactly("own", "shared");
  }

  @Test
  @DisplayName("AC-3.5 the version changes with everything that only pages show, and no other does")
  void hasVersion() throws IOException {
    String own = folder("own", "y.ttl", LABEL.formatted("a", "own"));
    var versions =
        List.of(
            pages("", "").version(),
            pages("", "name: Example").version(),
            pages("", "name: { en: Example }").version(),
            pages("", "languages: [en, nl]").version(),
            pages("", "prefixes: { ex: 'https://example.org/' }").version(),
            pages("", "labels: '%s'".formatted(own)).version(),
            pages("labels: '%s'".formatted(own), "").version());

    assertThat(versions).doesNotHaveDuplicates();
    assertThat(pages("", "").version()).isEqualTo(versions.getFirst());
  }

  @Test
  @DisplayName("013 AC-3.2 the start of the IRIs in the data, with or without a slash at the end")
  void readsDataBase() throws IOException {
    var links = new LinkTarget("https://production.example.org", "https://data.example.org");

    assertThat(pages("", "data-base: 'https://production.example.org'").links()).isEqualTo(links);
    assertThat(pages("", "data-base: 'https://production.example.org/'").links()).isEqualTo(links);
    assertThat(pages("", "").links()).isEqualTo(LinkTarget.UNCHANGED);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ftp://production.example.org",
        "production.example.org",
        "https://production.example.org/?a=b",
        "https://production.example.org/#a"
      })
  @DisplayName("013 AC-3.1 another start than an http(s) URL is refused")
  void refusesDataBase(String dataBase) throws IOException {
    assertThat(map("", "data-base: '%s'".formatted(dataBase)).violations())
        .containsExactly(
            "tenant 'example': the data-base '%s' is not an http(s) URL without query and fragment"
                .formatted(dataBase));
  }

  @ParameterizedTest
  @CsvSource({
    "https://Production.example.org, https://production.example.org",
    "HTTPS://production.example.org/, https://production.example.org",
    "https://production.example.org:443, https://production.example.org",
    "http://production.example.org:80/A, http://production.example.org/A"
  })
  @DisplayName("013 AC-3.4 a start that no IRI in the data is likely to have is refused")
  void refusesUnusualDataBase(String dataBase, String usual) throws IOException {
    assertThat(map("", "data-base: '%s'".formatted(dataBase)).violations())
        .containsExactly(
            "tenant 'example': the data-base '%s' is compared with the data letter by letter: write '%s'"
                .formatted(dataBase, usual));
    assertThat(map("", "data-base: '%s'".formatted(usual)).violations()).isEmpty();
    assertThat(map("", "data-base: 'https://production.example.org:8443'").violations()).isEmpty();
  }

  @Test
  @DisplayName("013 AC-3.3 the start of the IRIs changes the version of pages, and not that of RDF")
  void changesOnlyVersionOfPages() throws IOException {
    var without = map("", "");
    var with = map("", "data-base: 'https://production.example.org'");

    assertThat(with.rest().tenants().getFirst().pages().version())
        .isNotEqualTo(without.rest().tenants().getFirst().pages().version());
    assertThat(versionOfData(with)).isEqualTo(versionOfData(without));
  }

  private static String versionOfData(ConfigurationMapper.Result result) {
    return ConfigurationVersion.of(result.rest().tenants().getFirst(), null, result.dataSources());
  }

  @Test
  @DisplayName("AC-8.5 everything that is wrong is named at once")
  void namesEveryViolation() throws IOException {
    String shared = folder("shared", "x.ttl", "no Turtle");
    String empty = Files.createDirectory(directory.resolve("empty")).toUri().toString();

    var violations =
        map(
                "languages: [nl, dutch], labels: '%s'".formatted(shared),
                "languages: [no], labels: '%s', name: { nl_BE: ' ' }".formatted(empty))
            .violations();

    assertThat(violations)
        .anySatisfy(v -> assertThat(v).startsWith("defaults: the languages: 'dutch' is not a"))
        .anySatisfy(v -> assertThat(v).contains("shared/': x.ttl: not Turtle: [line: 1"))
        .contains(
            "tenant 'example': the languages: 'false' is not a language tag, such as nl",
            "tenant 'example': the name must not be blank",
            "tenant 'example': the labels in '" + empty + "': there is no label file")
        .anySatisfy(v -> assertThat(v).startsWith("tenant 'example': the name: 'nl"))
        .hasSize(6);
    assertThat(map("languages: []", "labels: 'https://example.org/'").violations())
        .containsExactly(
            "defaults: the languages must name at least one language",
            "tenant 'example': the labels in 'https://example.org/': the location does not start"
                + " with file: or classpath:");
  }

  private String folder(String name, String file, String text) throws IOException {
    Path folder = Files.createDirectories(directory.resolve(name));
    Files.writeString(folder.resolve(file), text);
    return folder.toUri().toString();
  }

  private static PageConfiguration pages(String defaults, String tenant) throws IOException {
    var result = map(defaults, tenant);
    assertThat(result.violations()).isEmpty();
    return result.rest().tenants().getFirst().pages();
  }

  private static ConfigurationMapper.Result map(String defaults, String tenant) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          defaults: { %s }
          data-sources:
            store: { kind: sparql, url: "http://localhost:1/sparql" }
          tenants:
            example: { base: "https://data.example.org", default-data-source: store%s }
        """
            .formatted(defaults, tenant.isEmpty() ? "" : ", " + tenant));
  }
}
