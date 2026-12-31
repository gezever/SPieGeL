package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Story 7 of feature 008: ask the endpoint about itself. Its data source is down. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.additional-location=classpath:sparql.yml",
      "stub.base=http://127.0.0.1:1"
    })
class SparqlServiceDescriptionTest {

  @LocalServerPort private int port;
  private Http http;

  @BeforeEach
  void connect() {
    http = new Http(port);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "*/*                 | text/turtle",
        "text/turtle         | text/turtle",
        "application/rdf+xml | application/rdf+xml",
        "application/n-triples | application/n-triples",
        "text/html, application/xhtml+xml, application/xml;q=0.9, */*;q=0.8 | text/turtle"
      })
  @DisplayName("AC-7.1, AC-7.2, AC-7.3 a GET without a query says what the endpoint can do")
  void describesItself(String accept, String type) {
    HttpResponse<String> answer = http.get("/sparql", "Accept", accept);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(header(answer, "Content-Type")).isEqualTo(type);
    assertThat(header(answer, "Vary")).isEqualTo("Accept");
    assertThat(header(answer, "Cache-Control")).isEqualTo("no-cache");
    assertThat(header(answer, "Link")).isNull();
    assertThat(
            holds(
                answer,
                """
                <https://data.example.org/sparql> a sd:Service ;
                  sd:endpoint <https://data.example.org/sparql> ;
                  sd:supportedLanguage sd:SPARQL11Query ;
                  sd:resultFormat formats:SPARQL_Results_JSON, formats:SPARQL_Results_XML,
                    formats:SPARQL_Results_CSV, formats:SPARQL_Results_TSV, formats:Turtle,
                    formats:JSON-LD, formats:N-Triples, formats:RDF_XML, formats:RDF_JSON ;
                  sh:declare [ sh:prefix "rdfs" ;
                    sh:namespace "http://www.w3.org/2000/01/rdf-schema#"^^xsd:anyURI ] ;
                  rdfs:comment ?comment .
                FILTER(CONTAINS(?comment, " 5 rows"))
                """))
        .isTrue();
  }

  @Test
  @DisplayName("AC-7.1, AC-7.2 it has the URL and the limits of its own domain, also in JSON-LD")
  void describesEachDomain() {
    HttpResponse<String> answer = http.get("/_part/sparql", "Accept", "*/*");
    assertThat(
            holds(
                answer,
                "<https://data.example.org/part/sparql> a sd:Service ; rdfs:comment ?c ."
                    + " FILTER(CONTAINS(?c, ' 2 rows'))"))
        .isTrue();

    HttpResponse<String> json = http.get("/sparql?_format=jsonld", "Accept", "*/*");
    assertThat(header(json, "Content-Type")).isEqualTo("application/ld+json");
    assertThat(json.body()).contains("\"id\":\"https://data.example.org/sparql\"");
  }

  @Test
  @DisplayName("AC-7.1 other parameters do not matter, and what is no RDF gives 406")
  void refusesOtherFormats() {
    assertThat(http.get("/sparql?timeout=1", "Accept", "*/*").statusCode()).isEqualTo(200);
    assertThat(http.exchange("HEAD", Http.HOST, "/sparql").statusCode()).isEqualTo(200);
    assertProblem(http.get("/sparql", "Accept", "text/csv"), 406, "not-acceptable");
    assertProblem(http.get("/sparql?_format=html", "Accept", "*/*"), 406, "not-acceptable");
    // An empty query is a query
    assertProblem(http.get("/sparql?query=", "Accept", "*/*"), 400, "invalid-query");
    // The data source is down indeed
    assertProblem(http.get("/sparql?query=ASK%7B%7D", "Accept", "*/*"), 502, "source-error");
  }

  private static boolean holds(HttpResponse<String> answer, String pattern) {
    Model model =
        RDFParser.fromString(
                answer.body(), RDFLanguages.contentTypeToLang(header(answer, "Content-Type")))
            .toModel();
    String query =
        """
        PREFIX sd: <http://www.w3.org/ns/sparql-service-description#>
        PREFIX sh: <http://www.w3.org/ns/shacl#>
        PREFIX formats: <http://www.w3.org/ns/formats/>
        PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
        PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
        ASK { %s }
        """;
    return QueryExecutionFactory.create(query.formatted(pattern), model).execAsk();
  }
}
