package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SourceAccess;
import be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.configuration.SparqlEndpointConfiguration;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceTimeoutException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Sends queries to one SPARQL endpoint, at one access level, over the SPARQL 1.1 Protocol, and has
 * each answer read while it comes in.
 *
 * <p>The messages of a data source and of Jena can hold anything, also the text of the query. They
 * never leave this class.
 */
final class SparqlClient {

  /** Reads an answer. It may stop before the end; the connection is then closed. */
  @FunctionalInterface
  interface AnswerReader {

    /**
     * Reads an answer.
     *
     * @param headers what the data source says about it
     * @param body the answer itself
     */
    void read(AnswerHeaders headers, InputStream body) throws IOException;
  }

  /**
   * What a data source says about an answer.
   *
   * @param contentType the content type, or an empty string if the answer names none
   * @param maxRows the number of rows at which the data source itself cuts off a table, if it says
   *     so. Virtuoso does, and still answers with status {@code 200}
   */
  record AnswerHeaders(String contentType, int maxRows) {

    static AnswerHeaders of(HttpHeaders headers) {
      return new AnswerHeaders(
          headers.firstValue("Content-Type").orElse(""),
          headers
              .firstValue("X-SPARQL-MaxRows")
              .filter(value -> value.matches("[0-9]{1,9}"))
              .map(Integer::valueOf)
              .orElse(Integer.MAX_VALUE));
    }
  }

  private final String dataSource;
  private final SourceAccess access;
  private final Duration timeout;
  private final HttpClient httpClient;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  /**
   * @param configuration the data source
   * @param level a level that it has
   */
  SparqlClient(SparqlEndpointConfiguration configuration, AccessLevel level) {
    // The public level is the usual one, and goes without saying
    this(
        "'%s'%s"
            .formatted(
                configuration.name(),
                level == AccessLevel.PUBLIC ? "" : " (level '" + level.id() + "')"),
        configuration.levels().get(level),
        configuration.timeout());
  }

  /**
   * @param dataSource what the data source is called in messages
   * @param access its address, and the account to send
   * @param timeout how long to wait for the answer to one query
   */
  SparqlClient(String dataSource, SourceAccess access, Duration timeout) {
    this.dataSource = dataSource;
    this.access = access;
    this.timeout = timeout;
    // Without redirects, so that SPieGeL only contacts the configured address (NFR-SEC-06)
    this.httpClient =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  /**
   * Runs a query within the time-out, from connecting to the end of the answer. The request has the
   * same time-out, but that one alone is not enough: it does not cover an answer that stops
   * halfway.
   *
   * @param purpose what the query is for, for the log
   * @param query the query, which is sent as it is
   * @param accept the media types that the reader can read
   * @throws SourceTimeoutException if the answer is not read in time
   * @throws SourceFailedException if there is no answer, or one that cannot be read
   */
  void run(String purpose, String query, String accept, AnswerReader reader) {
    run(purpose, List.of(Map.entry("query", query)), accept, reader);
  }

  /**
   * Runs a query like {@link #run(String, String, String, AnswerReader)}, with other parameters of
   * the protocol.
   *
   * @param parameters the names and values, with the query among them
   * @throws RefusedQueryException if the data source says that the query is wrong
   */
  void run(
      String purpose,
      List<Map.Entry<String, String>> parameters,
      String accept,
      AnswerReader reader) {
    inTime(
        purpose,
        () -> {
          send(purpose, request(parameters, accept), reader);
          return null;
        });
  }

  /**
   * Runs a query only to see whether the data source answers it.
   *
   * @return the HTTP status, whatever it is
   * @throws SourceFailedException if there is no answer
   */
  int status(String purpose, String query, String accept) {
    return inTime(
        purpose,
        () -> {
          HttpResponse<InputStream> response =
              exchange(request(List.of(Map.entry("query", query)), accept));
          response.body().close();
          return response.statusCode();
        });
  }

  private <T> T inTime(String purpose, Callable<T> question) {
    Future<T> answer = executor.submit(question);
    try {
      return answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      throw tooLate(purpose);
    } catch (ExecutionException e) {
      throw failure(purpose, e.getCause());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw failed(purpose, "interrupted");
    } finally {
      // Interrupts whoever still waits for data, which closes the connection
      answer.cancel(true);
    }
  }

  private HttpRequest request(List<Map.Entry<String, String>> parameters, String accept) {
    String form =
        parameters.stream()
            .map(
                parameter ->
                    parameter.getKey()
                        + "="
                        + URLEncoder.encode(parameter.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
    HttpRequest.Builder request =
        HttpRequest.newBuilder(access.url())
            .timeout(timeout)
            .header("Accept", accept)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form));
    if (access.credentials() != null) {
      // Without waiting for a 401: a store that also answers without an account never sends one.
      request.header("Authorization", access.credentials().basicAuthorisation());
    }
    return request.build();
  }

  private void send(String purpose, HttpRequest request, AnswerReader reader)
      throws IOException, InterruptedException {
    HttpResponse<InputStream> response = exchange(request);
    // Closing the body before its end closes the connection.
    try (InputStream body = response.body()) {
      if (response.statusCode() == 400) {
        throw new RefusedQueryException(message(purpose, "HTTP status 400"));
      }
      if (response.statusCode() != 200) {
        throw failed(purpose, "HTTP status " + response.statusCode());
      }
      reader.read(AnswerHeaders.of(response.headers()), body);
    }
  }

  /**
   * Sends a request, and sends it once more if the connection closes before any answer.
   *
   * <p>A data source may close an idle connection at the moment that it is used again. Java does
   * not repeat a {@code POST} by itself, but a query changes nothing and can be repeated.
   */
  private HttpResponse<InputStream> exchange(HttpRequest request)
      throws IOException, InterruptedException {
    try {
      return httpClient.send(request, BodyHandlers.ofInputStream());
    } catch (ConnectException | HttpTimeoutException e) {
      throw e;
    } catch (IOException e) {
      return httpClient.send(request, BodyHandlers.ofInputStream());
    }
  }

  private SourceFailedException failure(String purpose, Throwable failure) {
    StringBuilder reason = new StringBuilder();
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SourceFailedException known) {
        return known;
      }
      if (cause instanceof HttpTimeoutException) {
        return tooLate(purpose);
      }
      reason.append(reason.isEmpty() ? "" : ", ").append(cause.getClass().getSimpleName());
    }
    return failed(purpose, reason.toString());
  }

  /** The reason is for the log, and never holds a message of the data source or of Jena. */
  SourceFailedException failed(String purpose, String reason) {
    return new SourceFailedException(message(purpose, reason));
  }

  private String message(String purpose, String reason) {
    return "Data source %s failed for %s: %s".formatted(dataSource, purpose, reason);
  }

  private SourceTimeoutException tooLate(String purpose) {
    return new SourceTimeoutException(
        "Data source %s did not answer within %d ms for %s"
            .formatted(dataSource, timeout.toMillis(), purpose));
  }
}
