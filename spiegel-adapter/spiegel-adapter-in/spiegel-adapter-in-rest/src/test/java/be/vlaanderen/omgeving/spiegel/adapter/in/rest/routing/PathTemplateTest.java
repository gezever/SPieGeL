package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.view.RdfFormat;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PathTemplateTest {

  @Test
  @DisplayName("Values are as sent, patterns match the decoded value")
  void rawValuesDecodedPatterns() {
    PathTemplate template = PathTemplate.parse("/doc/{concept}/{name:[a-z ]+}");

    assertThat(template.match("/doc/x/a%20b"))
        .hasValue(new PathMatch("/doc/x/a%20b", null, Map.of("concept", "x", "name", "a%20b")));
    assertThat(template.match("/doc/x/a%21b")).isEmpty();
  }

  @Test
  @DisplayName("A format suffix is taken off before the pattern is matched")
  void takesSuffixOff() {
    assertThat(PathTemplate.parse("/doc/{id:[0-9]+}").match("/doc/42.jsonld"))
        .hasValue(new PathMatch("/doc/42", RdfFormat.JSON_LD, Map.of("id", "42")));
    assertThat(PathTemplate.parse("/eli/{*path}").match("/eli/a/b/1.rj"))
        .hasValue(new PathMatch("/eli/a/b/1", RdfFormat.RDF_JSON, Map.of("path", "a/b/1")));
    assertThat(PathTemplate.parse("/doc/{id}").match("/doc/1.0").orElseThrow().suffix()).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    "/doc/{id}, /doc/",
    "/doc/{id}, /doc/1/",
    "/doc/{id}, /doc/1/2",
    "/doc/{id}, /doc/.ttl",
    "/doc/{id}, /doc/a<b",
    "/doc/{id}, /doc/a%2",
    "/doc/{id}, /doc/..",
    "/doc/{id}, /doc/%2E%2e",
    "/doc/{id}, /DOC/1",
    "/eli/{*path}, /eli",
    "/eli/{*path}, /eli/",
    "/eli/{*path}, /eli/a//b",
    "/eli/{*path}, /eli/a/"
  })
  @DisplayName("Paths that do not match")
  void doesNotMatch(String template, String path) {
    assertThat(PathTemplate.parse(template).match(path)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "doc/{id} ; must start with '/'",
        "/doc/{id}/ ; must not end with '/'",
        "/doc//{id} ; has an empty segment",
        "/{name}-{version} ; the segment '{name}-{version}' is not valid: a variable takes a"
            + " whole segment, and its pattern has no '/'",
        "/{id}/{id} ; uses the variable 'id' twice",
        "/{base} ; must not have a variable called 'base'",
        "/{*path}/x ; nothing may follow the variable '{*path}'",
        "/{id:[0-9} ; the pattern of the variable 'id' does not compile: Unclosed"
            + " character class",
        "/{id:(a|b)} ; the pattern of the variable 'id' has a capturing group, use (?:…)"
            + " instead",
        "/{id ; the segment '{id' is not valid: a variable takes a whole segment, and its"
            + " pattern has no '/'",
        "/doc/* ; the segment '*' has a character that is not allowed",
        "/doc/x.ttl ; must not end in the suffix of a format"
      })
  @DisplayName("Templates that are refused, with the reason")
  void refuses(String template, String reason) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> PathTemplate.parse(template))
        .withMessage(reason);
  }

  @Test
  @DisplayName("A pattern may hold braces")
  void bracesInPattern() {
    PathTemplate template = PathTemplate.parse("/{year:[0-9]{4}}/{id}");

    assertThat(template.match("/2026/x")).isPresent();
    assertThat(template.match("/26/x")).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "/x/{a}/c, /x/b/{z}, true",
    "/doc/{a}/{b}, /doc/{c}/{d}, true",
    "/doc/{a:[0-9]+}, /doc/{b:[a-z]+}, true",
    "/eli/{*a}, /eli/{*b}, true",
    "/doc/{a}, /doc/{a}, true",
    "/x/{a}/c, /x/{a}/d, false",
    "/doc/{a}/{b}, /doc/b/{d}, false",
    "/doc/{a}, /doc/{a}/{b}, false",
    "/eli/{*a}, /abc/{*b}, false",
    "/eli/{*a}, /{one}/{two}, false"
  })
  @DisplayName("AC-5.6: which templates conflict")
  void conflicts(String one, String other, boolean expected) {
    assertThat(PathTemplate.parse(one).conflictsWith(PathTemplate.parse(other)))
        .isEqualTo(expected);
    assertThat(PathTemplate.parse(other).conflictsWith(PathTemplate.parse(one)))
        .isEqualTo(expected);
  }
}
