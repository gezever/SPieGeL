package be.vlaanderen.omgeving.spiegel.adapter.in.rest.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class RdfContentNegotiationStrategyTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "*/*                                         | ttl jsonld nt rdf rj",
        "application/*                               | jsonld nt rdf rj",
        "application/*+json                          | jsonld rj",
        "*/*;q=0.1, text/turtle;q=0                  | jsonld nt rdf rj",
        "application/*;q=0.9, application/ld+json;q=0.2, */*;q=0.5 | nt rdf rj ttl jsonld",
        "application/rdf+json, text/turtle;q=0.999   | rj ttl",
        "text/turtle;charset=utf-8                   | ttl",
        "application/ld+json;profile=x;q=0.3, application/ld+json;q=0.8, text/turtle;q=0.5"
            + " | jsonld ttl"
      })
  @DisplayName("FR-CN-08: the acceptable formats, the best one first")
  void ordersFormats(String accept, String expected) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Accept", accept);

    String formats =
        new RdfContentNegotiationStrategy()
            .resolveMediaTypes(new ServletWebRequest(request)).stream()
                .map(mediaType -> RdfFormat.ofMediaType(mediaType).orElseThrow().extension())
                .collect(Collectors.joining(" "));

    assertThat(formats).isEqualTo(expected);
  }
}
