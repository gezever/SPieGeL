package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.header;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.sparql.exec.http.QueryExecutionHTTP;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Clients that exist already, with their default settings. RDFLib, SPARQLWrapper and Comunica were
 * tried by hand, because they need Python and Node.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:sparql.yml")
class SparqlClientsTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();
  private static final String RESOURCE = "<https://data.example.org/id/organisatie/42>";

  @LocalServerPort private int port;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @Test
  @DisplayName("AC-1.7 Jena reads every kind of answer")
  void answersJena() {
    try (QueryExecution select =
        query("SELECT ?l { " + RESOURCE + " <http://www.w3.org/2000/01/rdf-schema#label> ?l }")) {
      assertThat(ResultSetFormatter.toList(select.execSelect()))
          .extracting(row -> row.getLiteral("l").getLanguage())
          .containsExactlyInAnyOrder("nl", "en");
    }
    try (QueryExecution ask = query("ASK { " + RESOURCE + " ?p ?o }")) {
      assertThat(ask.execAsk()).isTrue();
    }
    try (QueryExecution construct = query("CONSTRUCT WHERE { " + RESOURCE + " a ?type }")) {
      assertThat(construct.execConstruct().isEmpty()).isFalse();
    }
    try (QueryExecution describe = query("DESCRIBE " + RESOURCE)) {
      assertThat(describe.execDescribe().isEmpty()).isFalse();
    }
  }

  private QueryExecution query(String query) {
    return QueryExecutionHTTP.service("http://localhost:" + port + "/_part/sparql", query);
  }

  @Test
  @DisplayName("AC-1.7 the components of the predecessor get an answer that they can read")
  void answersPredecessor() {
    HttpResponse<String> answer =
        new Http(port)
            .post(
                "/sparql",
                "application/x-www-form-urlencoded; charset=UTF-8",
                "query=SELECT%20%3Fl%20%7B%20%3Fs%20rdfs%3Alabel%20%3Fl%20%7D%20LIMIT%201",
                "Accept",
                "application/sparql-results+json");

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(header(answer, "Content-Type")).isEqualTo("application/sparql-results+json");
    Map<String, Object> result = JsonParserFactory.getJsonParser().parseMap(answer.body());
    assertThat(result).containsOnlyKeys("head", "results");
  }
}
