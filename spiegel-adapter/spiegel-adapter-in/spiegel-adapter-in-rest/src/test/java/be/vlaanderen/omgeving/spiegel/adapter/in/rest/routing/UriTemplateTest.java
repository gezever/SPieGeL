package be.vlaanderen.omgeving.spiegel.adapter.in.rest.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UriTemplateTest {

  private static final String BASE = "https://data.example.org";

  @ParameterizedTest
  @CsvSource({
    "{base}/id/{id}, https://data.example.org/id/a%20$1",
    "/doc/{id}, https://data.example.org/doc/a%20$1",
    "https://other.example/{id}#id, https://other.example/a%20$1#id"
  })
  @DisplayName("Values are filled in as they are")
  void expands(String template, String expected) {
    assertThat(UriTemplate.parse(template, BASE, Set.of("id")).expand(Map.of("id", "a%20$1")))
        .isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{base}/{other}",
        "{base}",
        "id/{id}",
        "https://{id}.example/x",
        "https://{id}/x",
        "urn:x:{id}",
        "{base}/a b/{id}",
        "{base}/{id"
      })
  @DisplayName("Templates that are refused")
  void refuses(String template) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> UriTemplate.parse(template, BASE, Set.of("id")));
  }
}
