package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Story 5 of feature 009: what a value can do to a location. */
class LocationTemplateTest {

  private static final URI BASE = URI.create("https://data.example.org");
  private static final String RESOURCE = "https://data.example.org/id/a%20b/5?x=1&y=é";

  @ParameterizedTest
  @CsvSource({
    "https://x.example/{v}, a%20b;+&=, https://x.example/a%20b;+&=",
    "https://x.example/?v={v}, a%20b;+&=, https://x.example/?v=a%20b%3B%2B%26%3D",
    "https://x.example/#{v}, a/b?c, https://x.example/#a%2Fb%3Fc",
    "https://x.example/?v={v}, 100%, https://x.example/?v=100%25",
    "https://x.example/?v={v}, %2, https://x.example/?v=%252",
    "https://x.example/?v={v}, é€😀, https://x.example/?v=%C3%A9%E2%82%AC%F0%9F%98%80",
    "https://{v}.example.org/, a, https://a.example.org/",
    "https://app-{v}.example.org:8443/x, 7, https://app-7.example.org:8443/x",
    "/doc/{v}, .., https://data.example.org/doc/..",
    "{base}/doc/{v}, .., https://data.example.org/doc/..",
    "'https://x.example/?uri={base}/id/{v}', 5, 'https://x.example/?uri=https://data.example.org/id/5'",
  })
  @DisplayName("AC-5.3 a value is encoded for the place where it stands")
  void encodesForPlace(String template, String value, String location) {
    assertThat(location(template).expand(BASE, Map.of("v", value))).contains(location.strip());
  }

  @ParameterizedTest
  @CsvSource({
    "https://x.example/{resource}",
    "https://x.example/?uri={resource}",
    "https://x.example/#{resource}"
  })
  @DisplayName("AC-4.2 the URI of a resource is one value everywhere, and is decoded once")
  void encodesResource(String template) {
    String location = location(template).expand(BASE, Map.of(), RESOURCE).orElseThrow();

    assertThat(location)
        .isEqualTo(
            template.replace(
                "{resource}",
                "https%3A%2F%2Fdata.example.org%2Fid%2Fa%2520b%2F5%3Fx%3D1%26y%3D%C3%A9"));
    URI uri = URI.create(location);
    assertThat(uri.getPath() + uri.getQuery() + uri.getFragment()).contains(RESOURCE);
  }

  @Test
  @DisplayName("AC-5.2 for a described resource, a location on the domain itself is as strict")
  void refusesDotSegmentsOnOwnDomain() {
    assertThat(location("{base}/app/{v}").expand(BASE, Map.of("v", "%2e%2E"), RESOURCE)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "https://data.example.org/doc/{v}, true",
    "https://data.example.org:443/doc/{v}, true",
    "http://data.example.org/doc/{v}, false",
    "https://data.example.org:8443/doc/{v}, false",
    "https://www.example.org/doc/{v}, false",
    "https://{v}.example.org/doc, false",
  })
  @DisplayName("AC-5.2 an address that is written out can be the domain itself")
  void knowsOwnDomain(String template, boolean own) {
    assertThat(location(template).expand(BASE, Map.of("v", "a%2F.."), null).isPresent()).isFalse();
    assertThat(location(template).expand(BASE, Map.of("v", "a%2F..")).isPresent()).isEqualTo(own);
  }

  @Test
  @DisplayName("AC-5.2 a value cannot lead out of a domain whose public address has a path")
  void staysBelowPathOfBase() {
    URI base = URI.create("https://data.example.org/sub");
    Map<String, String> dots = Map.of("v", "%2e%2e/%2e%2e/admin");

    for (String template : List.of("/{v}", "{base}/doc/{v}", "https://data.example.org/sub/{v}")) {
      assertThat(location(template).expand(base, dots)).as(template).isEmpty();
      assertThat(location(template).expand(base, Map.of("v", "a..b"))).as(template).isPresent();
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://{v}/",
        "https://{v}.org/",
        "https://example.{v}/",
        "https://{v}x.org/",
        "https://{v}.0.1/",
        "https://{base}.example.org/",
        "https://user@x.example/{v}",
        "https://{v}@x.example/",
        "https://{v}:a@x.example.org/",
        "https://x.example:{v}/",
        "https://x.example{v}",
        "https://x.example",
        "https://x.example?v={v}",
        "https://x.example#{v}",
        "https://x%2eexample/{v}",
        "https:///{v}",
        "http{v}://x.example/",
        "ftp://x.example/{v}",
        "{v}",
        "{base}{v}",
      })
  @DisplayName("AC-4.5 a template that could lead to the host of someone else is refused")
  void refusesTemplate(String template) {
    assertThatThrownBy(() -> location(template))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("'" + template + "'");
  }

  @ParameterizedTest
  @ValueSource(strings = {"localhost:8080", "[::1]:8080", "192.0.2.1", "my_host.example"})
  @DisplayName("AC-4.5 a host without a variable can have any form")
  void acceptsHost(String host) {
    String template = "http://" + host + "/{v}";

    assertThat(location(template).expand(BASE, Map.of("v", "5"))).contains("http://" + host + "/5");
  }

  @Test
  @DisplayName("AC-5.1, AC-5.3 no value changes the host, the segments or the parameters")
  void randomValuesStayInPlace() {
    // What Tomcat lets through in a path, with more weight for what could do harm
    String[] pieces = {
      "a",
      "Z",
      "0",
      "-",
      ".",
      "..",
      "_",
      "~",
      "!",
      "$",
      "&",
      "'",
      "(",
      ")",
      "*",
      "+",
      ",",
      "=",
      ":",
      "@",
      "//",
      "%2e",
      "%2E",
      "%2f",
      "%5C",
      "%23",
      "%3F",
      "%26",
      "%25",
      "%0d%0a",
      "%C3%A9",
      "%40",
      "%3a",
      "evil.example"
    };
    LocationTemplate path = location("https://x.example.org/a/{v}/b?v={v}&w=1#{v}");
    LocationTemplate host = location("https://{v}.example.org/a/b?v=1&w=1");
    int filledIn = 0;
    int hosts = 0;
    for (long seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder();
      int length = 1 + random.nextInt(5);
      for (int i = 0; i < length; i++) {
        text.append(pieces[random.nextInt(pieces.length)]);
      }
      String value = text.toString();
      String segment = value.replace("/", "");
      // An endpoint does not answer a path without a value
      Optional<String> inPath =
          segment.isEmpty() ? Optional.empty() : path.expand(BASE, Map.of("v", segment));
      if (inPath.isPresent()) {
        filledIn++;
        URI uri = URI.create(inPath.get());
        assertThat(uri.getHost()).as("seed %d", seed).isEqualTo("x.example.org");
        assertThat(uri.getUserInfo()).isNull();
        assertThat(uri.getPort()).isEqualTo(-1);
        assertThat(uri.getRawPath().split("/", -1)).as("seed %d", seed).hasSize(4);
        assertThat(uri.getRawQuery().split("&", -1)).as("seed %d", seed).hasSize(2);
        assertThat(uri.getRawQuery().split("=", -1)).as("seed %d", seed).hasSize(3);
        assertThat(uri.normalize().getRawPath()).isEqualTo(uri.getRawPath());
      }
      var inHost = host.expand(BASE, Map.of("v", value));
      if (inHost.isPresent()) {
        hosts++;
        URI uri = URI.create(inHost.get());
        assertThat(uri.getHost()).as("seed %d", seed).isEqualTo(value + ".example.org");
        assertThat(uri.getHost().split("\\.")).as("seed %d", seed).hasSize(3);
        assertThat(uri.getRawPath()).isEqualTo("/a/b");
      }
    }
    assertThat(filledIn).isGreaterThan(5_000);
    assertThat(hosts).isGreaterThan(300);
  }

  private static LocationTemplate location(String text) {
    return LocationTemplate.of(new UriTemplate(text));
  }
}
