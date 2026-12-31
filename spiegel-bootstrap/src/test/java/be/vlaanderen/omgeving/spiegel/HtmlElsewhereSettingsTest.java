package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.EndpointConfiguration;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Story 4 of feature 009: where the configuration may send people. */
class HtmlElsewhereSettingsTest {

  private static final String WHERE = "endpoint 'product' of tenant 'example': ";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://products.example.org/product/{id}",
        "https://viewer.example.org/?uri={resource}",
        "https://{id}.example.org/view",
        "https://www.{id}.example.org/#{id}",
        "http://localhost:3000/{id}",
        "http://data.example.org:8080/doc/product/{id}",
        "{base}/app/product/{id}",
        // another port is another server
        "https://data.example.org:8443/doc/product/{id}",
      })
  @DisplayName("AC-4.1 to AC-4.3, AC-4.8 a document endpoint can have its HTML elsewhere")
  void acceptsLocation(String html) throws IOException {
    var result = map("https://data.example.org", "/doc/product/{id}", html);

    assertThat(result.violations()).isEmpty();
    assertThat(result.rest().tenants().getFirst().endpoints())
        .first()
        .extracting(product -> ((EndpointConfiguration.Document) product).html().text())
        .isEqualTo(html);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "ftp://x.example/{id} | is neither a path nor an http(s) URL",
        "products/{id} | is neither a path nor an http(s) URL",
        "/app/{id} | does not start with {base} or an http(s) address",
        "https://x.example?id={id} | does not start with a host, a port if need be, and a path",
        "https://me@x.example/{id} | does not start with a host, a port if need be, and a path",
        "https://x.example:{id}/ | does not start with a host, a port if need be, and a path",
        "https://x.example:70000/{id} | the port in the location",
        "https://{id}/ | does not end in two fixed names at least",
        "https://{id}.org/ | does not end in two fixed names at least",
        "https://{resource}.example.org/ | has {resource} in its host",
        "https://x.example/{number} | the variable 'number' of its html is not in the path",
        "https://x.example/my page/{id} | is not a URI",
        "https://x.example/{id | a brace in",
        "'' | no html",
      })
  @DisplayName("AC-4.5 a location that is wrong is refused, with the endpoint and the reason")
  void refusesLocation(String html, String reason) throws IOException {
    var result = map("https://data.example.org", "/doc/product/{id}", html);

    assertThat(result.violations()).singleElement().asString().startsWith(WHERE).contains(reason);
  }

  @ParameterizedTest
  @ValueSource(strings = {"https://{id}/", "https://{id}.org/", "https://x.example?id={id}"})
  @DisplayName("AC-5.1 a redirect endpoint cannot lead to any host either")
  void refusesLocationOfRedirect(String location) throws IOException {
    var result =
        map(
            "https://data.example.org",
            "thing: { kind: redirect, path: \"/id/{id}\", location: \"%s\" }".formatted(location));

    assertThat(result.violations())
        .singleElement()
        .asString()
        .startsWith("endpoint 'thing' of tenant 'example': the ")
        .contains(location);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "/doc/{concept}/{id} | {base}/doc/{concept}/{id} | product",
        "/doc/{concept}/{id} | {base}/doc/{concept}/{id}.html | product",
        "/doc/{concept}/{id} | {base}/app/{id} | other",
        "/doc/{concept}/{id} | {base}/app/p-{id}?x=1 | other",
        "/doc/{concept}/{id} | {base}/app/index.html | other",
        "/doc/{concept}/{id} | {base}/app/a%20b | other",
        "/doc/{concept}/{id} | {base}/app/{resource} | other",
        "/doc/{concept}/{id} | {base}/sparql#{id} | query",
        "/doc/{concept}/{id} | {base}/?uri={resource} | front",
        "/doc/{concept}/{id} | https://DATA.example.org/app/{id} | other",
        "/doc/{concept}/{id} | https://data.example.org:443/app/{id} | other",
        // a proxy often redirects from http to https, or the other way round
        "/doc/{concept}/{id} | http://data.example.org/app/{id} | other",
        "/doc/{concept}/{id} | http://data.example.org:80/app/{id} | other",
        "/doc/{concept}/{id} | http://{concept}.example.org/app/{id} | other",
        "/doc/{concept}/{id} | https://{concept}.example.org/app/{id} | other",
        "/doc/{concept:[a-z]+}/{id} | https://{concept}.example.org/app/{id} | other",
        "/doc/{concept}/{id} | https://{concept}.example.org/ | front",
        "/doc/{concept}/{id} | https://{concept}{id}.example.org/app/{id} | other",
        "/doc/{*path} | {base}/x/{path} | several",
        "/doc/{*path} | {base}/{path} | product",
        "/doc/{concept}/{id} | {base}/x/y/z | several",
      })
  @DisplayName("AC-4.6 a location that an endpoint of the domain would answer is refused")
  void refusesOwnEndpoint(String path, String html, String answers) throws IOException {
    var result = map("https://data.example.org", path, html);

    assertThat(result.violations())
        .isNotEmpty()
        .allSatisfy(
            violation ->
                assertThat(violation)
                    .startsWith("tenant 'example': the html '" + html + "' of endpoint 'product'"))
        .anySatisfy(violation -> assertThat(violation).contains("to endpoint '" + answers + "'"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "https://data.example.org | /doc/{concept}/{id} | {base}/app/view/{id}",
        "https://data.example.org | /doc/{concept}/{id} | {base}/app/",
        "https://data.example.org | /doc/{concept}/{id} | {base}/app/index.php?id={id}",
        "https://data.example.org | /doc/{concept}/{id} | {base}/sparql.html?id={id}",
        "https://data.example.org | /doc/{concept:(?!data$).*}/{id} | https://{concept}.example.org/app/{id}",
        "https://data.example.org | /doc/{concept}/{id} | https://{concept}.apps.example.org/app/{id}",
        "https://data.example.org/sub | /doc/{concept}/{id} | https://data.example.org/app/{id}",
        "https://data.example.org/sub | /doc/{concept}/{id} | https://data.example.org/sub/view/{id}/x",
      })
  @DisplayName("AC-4.3, AC-4.6 another application can be on the same host")
  void acceptsPathBesideEndpoints(String base, String path, String html) throws IOException {
    assertThat(map(base, path, html).violations()).isEmpty();
  }

  @Test
  @DisplayName("AC-4.3, AC-4.6 the README has a pattern that leaves out the other application")
  void acceptsPatternOfReadme() throws IOException {
    String endpoint =
        "all: { kind: document, path: \"/%s/{id}\", resource: \"{base}/id/{id}\", html: \"{base}/app/{id}\" }";

    assertThat(
            map("https://data.example.org", endpoint.formatted("{concept:(?!app$).*}"))
                .violations())
        .isEmpty();
    assertThat(map("https://data.example.org", endpoint.formatted("{concept}")).violations())
        .hasSize(1);
  }

  @Test
  @DisplayName("AC-4.6 the path in the public address is not a part of the path of an endpoint")
  void looksBelowPathOfBase() throws IOException {
    String base = "https://data.example.org/sub";

    for (String html :
        List.of(
            "https://data.example.org/sub/app/{id}", "https://data.example.org/{concept}/app/1")) {
      assertThat(map(base, "/doc/{concept}/{id}", html).violations())
          .singleElement()
          .asString()
          .contains("to endpoint 'other' (/app/{id:[0-9a-z ]+})");
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{base}/context/{id}",
        "{base}/assets/{id}",
        "{base}/assets/view/{id}",
        "https://data.example.org/context/{id}"
      })
  @DisplayName("AC-4.6 a location where SPieGeL has its own files is refused")
  void refusesOwnFiles(String html) throws IOException {
    assertThat(map("https://data.example.org", "/doc/product/{id}", html).violations())
        .singleElement()
        .asString()
        .startsWith("tenant 'example': the html '" + html + "' of endpoint 'product'")
        .contains("belongs to SPieGeL");
  }

  @Test
  @DisplayName("AC-4.7 an endpoint of another kind has no HTML to have elsewhere")
  void refusesOtherKinds() throws IOException {
    var result =
        map(
            "https://data.example.org",
            """
            thing: { kind: redirect, path: "/id/{id}", location: "/doc/{id}", html: "https://x.example/" }
            query: { kind: sparql, path: /sparql, html: "https://x.example/" }
            """);

    assertThat(result.violations())
        .containsExactly(
            "endpoint 'thing' of tenant 'example': a redirect endpoint has no html",
            "endpoint 'query' of tenant 'example': a SPARQL endpoint has no html");
  }

  @Test
  @DisplayName("AC-4.5 it is not clear what {resource} is if a variable of the path has that name")
  void refusesVariableWithNameOfPlaceholder() throws IOException {
    var result =
        map("https://data.example.org", "/doc/product/{resource}", "https://x.example/{resource}");

    assertThat(result.violations())
        .singleElement()
        .asString()
        .startsWith(WHERE)
        .contains("a variable called 'resource'");
    assertThat(map("https://data.example.org", "/doc/product/{resource}", null).violations())
        .isEmpty();
  }

  /** The configuration of a domain with several endpoints, of which one can have a location. */
  private static ConfigurationMapper.Result map(String base, String path, String html)
      throws IOException {
    String variable =
        path.contains("{*") ? "path" : path.contains("{resource}") ? "resource" : "id";
    return map(
        base,
        """
        product: { kind: document, path: "%s", resource: "{base}/id/{%s}"%s }
        other: { kind: document, path: "/app/{id:[0-9a-z ]+}", resource: "{base}/id/{id}" }
        query: { kind: sparql, path: /sparql }
        front: { kind: document, path: /, resource: "{base}/" }
        several: { kind: redirect, path: "/x/{*path}", location: "https://x.example/{path}" }
        """
            .formatted(path, variable, html == null ? "" : ", html: \"" + html + "\""));
  }

  private static ConfigurationMapper.Result map(String base, String endpoints) throws IOException {
    return ConfigurationMapperTest.map(
        """
        spiegel:
          data-sources: { store: { kind: sparql, url: "http://localhost:1/sparql" } }
          tenants:
            example:
              base: %s
              default-data-source: store
              endpoints:
        """
                .formatted(base)
            + endpoints.indent(8));
  }
}
