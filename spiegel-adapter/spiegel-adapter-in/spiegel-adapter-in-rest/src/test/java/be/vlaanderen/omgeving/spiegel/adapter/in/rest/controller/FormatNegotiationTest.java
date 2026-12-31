package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class FormatNegotiationTest {

  private static final String ALL = "ttl jsonld nt rdf rj";

  /** The formats of a domain without a context. */
  private static final List<Format> WITHOUT_JSON =
      List.of(Format.TURTLE, Format.JSON_LD, Format.N_TRIPLES, Format.RDF_XML, Format.RDF_JSON);

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          */*                                                            | ttl jsonld nt rdf rj
          ''                                                             | ttl jsonld nt rdf rj
          application/rdf+xml                                            | rdf
          application/ld+json;q=0.5, text/turtle;q=0.9                   | ttl jsonld
          application/rdf+xml, application/ld+json                       | jsonld rdf
          application/rdf+json, application/n-triples                    | nt rj
          */*;q=0.1, text/turtle;q=0                                     | jsonld nt rdf rj
          */*, application/rdf+xml;q=0.2                                 | ttl jsonld nt rj rdf
          text/*;q=0.5, application/n-triples;q=0.3                      | ttl nt
          application/*, text/turtle;q=0.9                               | jsonld nt rdf rj ttl
          text/html, application/xhtml+xml, */*;q=0.8                    | ttl jsonld nt rdf rj
          application/ld+json;profile="http://www.w3.org/ns/json-ld#compacted"    | jsonld
          application/ld+json;profile="x";q=0.1, application/ld+json, text/turtle;q=0.5 | jsonld ttl
          TEXT/Turtle; charset=utf-8                                     | ttl
          """)
  @DisplayName("FR-CN-08 the formats follow the client's quality, then SPieGeL's preference")
  void ordersFormats(String accept, String expected) {
    assertThat(formats(accept)).isEqualTo(expected);
  }

  @Test
  @DisplayName("AC-3.4 without an Accept header, every format is acceptable")
  void acceptsAllWithoutHeader() {
    assertThat(formats(new MockHttpServletRequest())).isEqualTo(ALL);
  }

  @Test
  @DisplayName("Several Accept headers count as one")
  void joinsHeaders() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Accept", "application/rdf+xml");
    request.addHeader("Accept", "text/turtle;q=0.5");

    assertThat(formats(request)).isEqualTo("rdf ttl");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "*/* | ttl jsonld",
        "text/* | ttl",
        "text/*, application/ld+json;q=0.5 | ttl jsonld",
        "text/html | html",
        "text/html;charset=utf-8 | html",
        "text/html, */*;q=0.8 | html ttl jsonld",
        "text/html;q=0.8, */* | ttl jsonld html",
        "text/turtle, text/html | html ttl",
        "text/html;q=0, */* | ttl jsonld",
      })
  @DisplayName("Feature 009, AC-2.3, AC-2.4 a format can count only for who names it")
  void canCountByNameOnly(String accept, String expected) {
    var negotiation =
        new FormatNegotiation<>(
            List.of(Format.HTML, Format.TURTLE, Format.JSON_LD), Set.of(Format.HTML));

    assertThat(negotiation.accepted(List.of(accept)))
        .extracting(Format::extension)
        .containsExactly(expected.split(" "));
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/html", "application/json", "text/turtle;q=0", "*/*;q=0"})
  @DisplayName("AC-3.11 nothing acceptable gives not-acceptable")
  void refusesOtherTypes(String accept) {
    assertProblem(accept, ProblemType.NOT_ACCEPTABLE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/turtle;q=abc", "text/turtle;q=2", "turtle", "text/", "a/b/c"})
  @DisplayName("AC-3.17 an Accept header that cannot be read gives invalid-request")
  void refusesUnreadableHeader(String accept) {
    assertProblem(accept, ProblemType.INVALID_REQUEST);
  }

  private static void assertProblem(String accept, ProblemType type) {
    assertThatThrownBy(() -> formats(accept))
        .isInstanceOfSatisfying(
            ProblemException.class, problem -> assertThat(problem.type()).isEqualTo(type));
  }

  private static String formats(String accept) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Accept", accept);
    return formats(request);
  }

  private static String formats(MockHttpServletRequest request) {
    return List.copyOf(
            new FormatNegotiation<>(WITHOUT_JSON).resolveMediaTypes(new ServletWebRequest(request)))
        .stream()
        .map(type -> Format.of(type).extension())
        .collect(Collectors.joining(" "));
  }
}
