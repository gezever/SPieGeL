package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.QueryCatalogue;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceFailedException;
import be.vlaanderen.omgeving.spiegel.application.port.out.DataSourceTimeoutException;
import be.vlaanderen.omgeving.spiegel.application.port.out.ResourceRepository;
import be.vlaanderen.omgeving.spiegel.model.Profile;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.apache.jena.atlas.AtlasException;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.query.ParameterizedSparqlString;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.shared.JenaException;

/**
 * Describes resources with the configured queries, over the SPARQL 1.1 Protocol.
 *
 * <p>A query is sent as text and not parsed first, so that the syntax of one particular store works
 * (ADR 0011). The messages of Jena's exceptions can hold the text of a query, and those of a data
 * source can hold anything. Neither leaves this class.
 */
public class SparqlEndpointRepository implements ResourceRepository {

  private static final String RESOURCE_VARIABLE = "resource";
  private static final Pattern RESOURCE = Pattern.compile("[?$]" + RESOURCE_VARIABLE + "\\b");

  /** The parts of a query in which a question mark is not the start of a variable. */
  private static final Pattern QUOTED =
      Pattern.compile(
          String.join(
              "|",
              "\\\\.", // an escape in a local name, such as ex:driver\\'s
              "<[^<>\"{}|^`\\\\\\x00-\\x20]*+>", // an IRI
              "#[^\\r\\n]*+", // a comment
              "\"\"\"(?:[^\"\\\\]++|\\\\.|\"(?!\"\"))*+\"\"\"", // the four kinds of string
              "'''(?:[^'\\\\]++|\\\\.|'(?!''))*+'''",
              "\"(?:[^\"\\\\\\r\\n]++|\\\\.)*+\"",
              "'(?:[^'\\\\\\r\\n]++|\\\\.)*+'"),
          Pattern.DOTALL);

  private static final String ACCEPT =
      "application/n-triples, text/turtle;q=0.8, application/rdf+xml;q=0.5";

  /** No JSON-LD: its contexts would make SPieGeL fetch URLs that the data chooses. */
  private static final Set<Lang> LANGUAGES = Set.of(Lang.NTRIPLES, Lang.TURTLE, Lang.RDFXML);

  private final SparqlEndpointConfiguration configuration;
  private final HttpClient httpClient;
  private final QueryCatalogue queries;

  SparqlEndpointRepository(
      SparqlEndpointConfiguration configuration, HttpClient httpClient, QueryCatalogue queries) {
    this.configuration = configuration;
    this.httpClient = httpClient;
    this.queries = queries;
  }

  @Override
  public Optional<Graph> findByResource(
      UserContext userContext, SpResource resource, Profile profile) {
    // Everything that SPieGeL itself can find wrong with the queries comes before the first
    // request.
    List<String> bound =
        queries.queries(resource.endpoint(), profile).stream()
            .map(query -> bind(query, resource, profile))
            .toList();
    Graph description = GraphMemFactory.createDefaultGraph();
    for (String query : bound) {
      parseInto(description, send(query), resource);
    }
    return description.isEmpty() ? Optional.empty() : Optional.of(description);
  }

  /**
   * Fills in the resource as an IRI, never as text (NFR-SEC-04).
   *
   * <p>Jena replaces the variable wherever it finds it, also inside a string or another IRI. There,
   * the value from the request would become a part of the text of the query.
   */
  static String bind(String query, SpResource resource, Profile profile) {
    boolean quoted =
        QUOTED
            .matcher(query)
            .results()
            .map(MatchResult::group)
            .anyMatch(token -> !token.startsWith("#") && RESOURCE.matcher(token).find());
    if (quoted) {
      throw new IllegalStateException(
          "A query of the endpoint %s, profile %s, uses ?resource inside a string or an IRI"
              .formatted(resource.endpoint(), profile.name()));
    }
    ParameterizedSparqlString template = new ParameterizedSparqlString(query);
    template.setIri(RESOURCE_VARIABLE, resource.uri());
    return template.toString();
  }

  private HttpResponse<byte[]> send(String query) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(configuration.url())
            .header("Accept", ACCEPT)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(
                BodyPublishers.ofString(
                    "query=" + URLEncoder.encode(query, StandardCharsets.UTF_8)));
    if (configuration.credentials() != null) {
      // Without waiting for a 401: a store that also answers without an account never sends one.
      request.header("Authorization", configuration.credentials().basicAuthorisation());
    }
    HttpResponse<byte[]> response = exchange(request.build());
    if (response.statusCode() != 200) {
      throw failed("answered with status " + response.statusCode());
    }
    return response;
  }

  /**
   * Sends a request, and sends it once more if the connection closes before any answer.
   *
   * <p>A data source may close an idle connection at the moment that it is used again. Java does
   * not repeat a {@code POST} by itself, but a query changes nothing and can be repeated.
   */
  private HttpResponse<byte[]> exchange(HttpRequest request) {
    // The time-out of HttpRequest may end when the headers arrive. This one covers the whole
    // answer, and both attempts together.
    long deadline = System.nanoTime() + configuration.timeout().toNanos();
    AtomicBoolean answered = new AtomicBoolean();
    BodyHandler<byte[]> handler =
        head -> {
          answered.set(true);
          return BodySubscribers.ofByteArray();
        };
    boolean first = true;
    while (true) {
      CompletableFuture<HttpResponse<byte[]>> answer = httpClient.sendAsync(request, handler);
      try {
        return answer.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
      } catch (TimeoutException e) {
        answer.cancel(true);
        throw tooLate();
      } catch (InterruptedException e) {
        answer.cancel(true);
        Thread.currentThread().interrupt();
        throw failed("was interrupted");
      } catch (ExecutionException e) {
        Throwable cause = e.getCause();
        if (cause instanceof HttpTimeoutException) {
          throw tooLate();
        }
        boolean closed =
            cause instanceof IOException && !(cause instanceof ConnectException) && !answered.get();
        if (!first || !closed) {
          throw failed("could not be read: " + cause.getClass().getSimpleName());
        }
        first = false;
      }
    }
  }

  private void parseInto(Graph description, HttpResponse<byte[]> response, SpResource resource) {
    Lang language =
        response
            .headers()
            .firstValue("Content-Type")
            .map(contentType -> contentType.split(";", 2)[0].strip())
            .map(RDFLanguages::contentTypeToLang)
            .filter(LANGUAGES::contains)
            .orElseThrow(() -> failed("answered with a content type that cannot be used"));
    try {
      RDFParser.source(new ByteArrayInputStream(response.body()))
          .lang(language)
          .base(resource.uri())
          .errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError())
          .parse(description);
    } catch (JenaException | AtlasException e) {
      throw failed("gave a result that cannot be parsed");
    }
  }

  private DataSourceFailedException failed(String reason) {
    return new DataSourceFailedException("The data source " + configuration.name() + " " + reason);
  }

  private DataSourceTimeoutException tooLate() {
    return new DataSourceTimeoutException(
        "The data source %s did not answer within %s"
            .formatted(configuration.name(), configuration.timeout()));
  }
}
