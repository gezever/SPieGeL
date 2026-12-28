package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** FR-4 of feature 003: the versions of a tenant's context. */
class JsonLdContextsTest {

  private static final String LABEL =
      "'label': {'@id': 'rdfs:label', '@container': ['@language', '@set']}";

  private final List<String> violations = new ArrayList<>();

  @Test
  @DisplayName("FR-4 the highest version is in use, by number and not by text")
  void usesHighestVersion() {
    Map<String, String> files = new HashMap<>();
    for (int minor = 0; minor <= 10; minor++) {
      files.put("v1." + minor + ".jsonld", context(LABEL));
    }

    JsonLdContexts contexts = JsonLdContexts.read(files, null, violations::add);

    assertThat(violations).isEmpty();
    assertThat(contexts.inUse()).hasToString("v1.10");
    assertThat(contexts.files()).hasSize(11).containsKeys(ContextVersion.parse("v1.9"));
  }

  @Test
  @DisplayName("AC-4.6 an older version can stay in use, and every file is kept as it is")
  void usesConfiguredVersion() {
    String older = context(LABEL);
    String newer = context(LABEL + ", 'naam': {'@id': 'rdfs:naam'}").indent(2);

    JsonLdContexts contexts =
        JsonLdContexts.read(
            Map.of("v1.0.jsonld", older, "v1.1.jsonld", newer), "v1.0", violations::add);

    assertThat(violations).isEmpty();
    assertThat(contexts.inUse()).hasToString("v1.0");
    assertThat(contexts.current().term(rdfs("naam"), ValueKind.TEXT)).isNull();
    assertThat(contexts.files())
        .containsEntry(ContextVersion.parse("v1.0"), older)
        .containsEntry(ContextVersion.parse("v1.1"), newer);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '\0',
      textBlock =
          """
          'naam': {'@id': 'rdfs:naam'}                                           | v1.1.jsonld: 'label' of v1.0 is missing
          'label': {'@id': 'rdfs:naam', '@container': ['@language', '@set']}     | v1.1.jsonld: 'label' is not the same as in v1.0
          'label': {'@id': 'rdfs:label', '@container': '@language'}              | v1.1.jsonld: 'label' is not the same as in v1.0
          'label': {'@id': 'rdfs:label', '@type': '@id', '@container': '@set'}   | v1.1.jsonld: 'label' is not the same as in v1.0
          'label': 'rdfs:label'                                                  | v1.1.jsonld: 'label' is not the same as in v1.0
          """)
  @DisplayName("AC-4.3 a minor version that changes or removes a term is refused, a major one not")
  void minorVersionOnlyAdds(String entries, String violation) {
    JsonLdContexts.read(
        Map.of("v1.0.jsonld", context(LABEL), "v1.1.jsonld", context(entries)),
        null,
        violations::add);

    assertThat(violations).containsExactly(violation);

    violations.clear();
    JsonLdContexts.read(
        Map.of("v1.0.jsonld", context(LABEL), "v2.0.jsonld", context(entries)),
        null,
        violations::add);

    assertThat(violations).isEmpty();
  }

  @Test
  @DisplayName("AC-4.3 another way to write the same term is not a change; another prefix is one")
  void comparesMeaning() {
    String written =
        """
        'label': {'@container': ['@set', '@language'],
          '@id': 'http://www.w3.org/2000/01/rdf-schema#label'}
        """;
    JsonLdContexts.read(
        Map.of("v1.0.jsonld", context(LABEL), "v1.1.jsonld", context(written)),
        null,
        violations::add);
    assertThat(violations).isEmpty();

    JsonLdContexts.read(
        Map.of(
            "v1.0.jsonld",
            context("'ex': 'https://example.org/a#'"),
            "v1.1.jsonld",
            context("'ex': 'https://example.org/b#'")),
        null,
        violations::add);
    assertThat(violations).containsExactly("v1.1.jsonld: 'ex' is not the same as in v1.0");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          v1.0 v1.2           | version v1.1 is missing
          v1.1                | version v1.0 is missing
          v2.0                | version v1.0 is missing
          v1.0 v3.0           | version v2.0 is missing
          v1.0 v2.1           | version v2.0 is missing
          """)
  @DisplayName("AC-4.5 a version that is missing before or between others is named")
  void refusesGaps(String versions, String violation) {
    Map<String, String> files = new HashMap<>();
    for (String version : versions.split(" ")) {
      files.put(version + ".jsonld", context(LABEL));
    }

    JsonLdContexts.read(files, null, violations::add);

    assertThat(violations).containsExactly(violation);
  }

  @Test
  @DisplayName("AC-4.5 a version in use that does not exist is refused")
  void refusesUnknownVersionInUse() {
    Map<String, String> files = Map.of("v1.0.jsonld", context(LABEL));

    JsonLdContexts.read(files, "v1.1", violations::add);
    JsonLdContexts.read(files, "1.0", violations::add);

    assertThat(violations)
        .containsExactly(
            "the version 'v1.1' to use does not exist", "the version '1.0' to use does not exist");
  }

  @ParameterizedTest
  @CsvSource({
    "v1.1.json",
    "v1.jsonld",
    "1.0.jsonld",
    "v1.01.jsonld",
    "v0.1.jsonld",
    "v1.0.jsonld.bak",
    "v99999999999.0.jsonld"
  })
  @DisplayName("A file with another name is refused, because it may be a typing error")
  void refusesOtherNames(String name) {
    JsonLdContexts.read(
        Map.of("v1.0.jsonld", context(LABEL), name, context(LABEL)), null, violations::add);

    assertThat(violations)
        .containsExactly(name + ": the name is not that of a version, such as v1.0.jsonld");
  }

  @Test
  @DisplayName("AC-4.4 every faulty file is named; a folder without a context is refused")
  void namesEveryFile() {
    assertThat(
            JsonLdContexts.read(
                Map.of("v1.0.jsonld", "{", "v1.1.jsonld", "[]"), null, violations::add))
        .isNull();
    assertThat(violations)
        .hasSize(2)
        .anyMatch(violation -> violation.startsWith("v1.0.jsonld: "))
        .anyMatch(violation -> violation.startsWith("v1.1.jsonld: "));

    violations.clear();
    assertThat(JsonLdContexts.read(Map.of(), null, violations::add)).isNull();
    assertThat(violations).containsExactly("there is no context");
  }

  private static String rdfs(String name) {
    return "http://www.w3.org/2000/01/rdf-schema#" + name;
  }

  private static String context(String entries) {
    return """
    {"@context": {"id": "@id", "type": {"@id": "@type", "@container": "@set"},
    "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
    %s}}
    """
        .formatted(entries.replace('\'', '"'));
  }
}
