package be.vlaanderen.omgeving.spiegel;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryParseException;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFLanguages;
import org.springframework.http.MediaType;

/**
 * A data source for tests, on a free port of this machine. At {@code /sparql} it runs queries on
 * the data in {@code data.ttl}, and keeps them. Its other paths each go wrong in their own way.
 */
final class StubSparqlEndpoint {

  /** In every error that this data source gives. No response of SPieGeL may hold it. */
  static final String SECRET = "secret-of-the-store";

  /** The account {@code reader} with the password {@code s3cret}, for {@code /protected}. */
  private static final String AUTHORISATION = "Basic cmVhZGVyOnMzY3JldA==";

  private final Model data = RDFDataMgr.loadModel("data.ttl");
  private final Map<String, Model> byAccount = new ConcurrentHashMap<>();
  private final List<String> queries = new CopyOnWriteArrayList<>();
  private final List<String> forms = new CopyOnWriteArrayList<>();
  private final AtomicInteger cutOff = new AtomicInteger();
  private final AtomicInteger running = new AtomicInteger();
  private final AtomicInteger peak = new AtomicInteger();
  private volatile CountDownLatch gate = new CountDownLatch(0);
  private volatile HttpHandler script =
      exchange -> answer(exchange, 500, "text/plain", new byte[0]);
  private volatile boolean broken;
  private volatile String version = "first";
  private volatile HttpHandler versionAnswer;
  private final AtomicInteger versionReadings = new AtomicInteger();
  private final HttpServer server;

  StubSparqlEndpoint() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    handle("/sparql", this::runQuery);
    // Stores that divide the members of a list wrongly
    handle(
        "/unsorted",
        exchange -> runQuery(exchange, query -> query.replace("ORDER BY STR(?member)", "")));
    handle(
        "/ignoring-case",
        exchange ->
            runQuery(
                exchange,
                query -> query.replace("STR(?member)", "LCASE(STR(?member)) STR(?member)")));
    handle(
        "/without-labels",
        exchange -> {
          byte[] body = exchange.getRequestBody().readAllBytes();
          exchange.setStreams(new ByteArrayInputStream(body), null);
          if (broken && new String(body, StandardCharsets.UTF_8).contains("VALUES+%3Fterm")) {
            answer(exchange, 500, "text/plain", SECRET.getBytes());
          } else {
            runQuery(exchange);
          }
        });
    handle("/failing", exchange -> answer(exchange, 500, "text/plain", SECRET.getBytes()));
    handle(
        "/garbage", exchange -> answer(exchange, 200, "text/turtle", (SECRET + " <").getBytes()));
    handle("/html", exchange -> answer(exchange, 200, "text/html", SECRET.getBytes()));
    handle(
        "/moved",
        exchange -> {
          exchange.getResponseHeaders().add("Location", base() + "/sparql");
          answer(exchange, 307, "text/plain", new byte[0]);
        });
    handle(
        "/protected",
        exchange -> {
          // Without the right account it still answers, but shows nothing
          String account = exchange.getRequestHeaders().getFirst("Authorization");
          if (AUTHORISATION.equals(account)) {
            runQuery(exchange);
          } else {
            answer(exchange, 200, "text/turtle", new byte[0]);
          }
        });
    handle(
        "/levels",
        exchange -> {
          Model own = byAccount.get(account(exchange));
          if (own == null) {
            answer(exchange, 401, "text/plain", SECRET.getBytes());
          } else {
            runQuery(exchange, UnaryOperator.identity(), own);
          }
        });
    handle("/numbers/nt", exchange -> sendNumbers(exchange, "application/n-triples"));
    handle("/numbers/ttl", exchange -> sendNumbers(exchange, "text/turtle"));
    handle("/numbers/rdf", exchange -> sendNumbers(exchange, "application/rdf+xml"));
    handle("/scripted", exchange -> script.handle(exchange));
    handle("/busy", this::answerSlowly);
    handle(
        "/held",
        exchange -> {
          try {
            gate.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          runQuery(exchange);
        });
    handle("/versioned", this::answerVersion);
    handle("/silent", exchange -> pause());
    handle(
        "/stalling",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "text/turtle");
          exchange.sendResponseHeaders(200, 0);
          exchange.getResponseBody().write("<https://data.example.org/id/a> a <".getBytes());
          exchange.getResponseBody().flush();
          pause();
        });
    server.start();
  }

  /** The address without a path. */
  String base() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  String url() {
    return base() + "/sparql";
  }

  /** The data of {@code /sparql}, to add to before the first query. */
  Model data() {
    return data;
  }

  /** What an account sees at {@code /levels}, where any other account gets {@code 401}. */
  Model data(String account) {
    return byAccount.computeIfAbsent(account, any -> ModelFactory.createDefaultModel());
  }

  /** The name of the account of a request, or an empty text. */
  static String account(HttpExchange exchange) {
    String header = exchange.getRequestHeaders().getFirst("Authorization");
    return header == null
        ? ""
        : new String(
                Base64.getDecoder().decode(header.substring("Basic ".length())),
                StandardCharsets.UTF_8)
            .split(":")[0];
  }

  /** Makes {@code /scripted} answer with this. */
  void setScript(HttpHandler script) {
    this.script = script;
  }

  /** Makes {@code /scripted} answer with this. */
  void setScript(int status, String type, String body) {
    script = exchange -> answer(exchange, status, type, body.getBytes(StandardCharsets.UTF_8));
  }

  /** The bodies of the requests to {@code /sparql}, in order and as they were sent. */
  List<String> forms() {
    return forms;
  }

  /** The queries that were run, in order. */
  List<String> queries() {
    return queries;
  }

  int requestCount() {
    return queries.size();
  }

  /** The number of queries that {@code /busy} is running now. */
  int runningCount() {
    return running.get();
  }

  /** The highest number of queries that {@code /busy} ran at the same time since the last call. */
  int takePeak() {
    return peak.getAndSet(0);
  }

  /** Sets the version of the data at {@code /versioned}, and has it read without a failure. */
  void setVersion(String version) {
    this.version = version;
    this.versionAnswer = null;
  }

  /** Makes {@code /versioned} give another answer to a query for the version. */
  void setVersionAnswer(int status, String type, String body) {
    versionAnswer = exchange -> answer(exchange, status, type, body.getBytes());
  }

  /** How often the version was asked for. */
  int versionCount() {
    return versionReadings.get();
  }

  /**
   * Answers a {@code SELECT} with the version of the data, and any other query with a triple that
   * holds the version at the moment that the query arrived. There is nothing about a resource with
   * a URI such as {@code /only-in-b}, except in the version {@code b}.
   */
  private void answerVersion(HttpExchange exchange) throws IOException {
    String query = query(exchange);
    if (query.startsWith("SELECT")) {
      versionReadings.incrementAndGet();
      HttpHandler other = versionAnswer;
      if (other != null) {
        other.handle(exchange);
      } else {
        String result =
            """
            {"head": {"vars": ["v"]},
             "results": {"bindings": [{"v": {"type": "literal", "value": "%s"}}]}}
            """;
        answer(
            exchange, 200, "application/sparql-results+json", result.formatted(version).getBytes());
      }
      return;
    }
    String atArrival = version;
    queries.add(query);
    running.incrementAndGet();
    try {
      gate.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      running.decrementAndGet();
    }
    Matcher only = Pattern.compile("/only-in-([^>]+)>").matcher(query);
    String triple =
        only.find() && !only.group(1).equals(atArrival)
            ? ""
            : "<https://example.org/a> <https://example.org/ns/version> \"%s\" ."
                .formatted(atArrival);
    answer(exchange, 200, "application/n-triples", triple.getBytes());
  }

  /** Makes every query to {@code /busy} fail, or for labels at {@code /without-labels}. */
  void setBroken(boolean broken) {
    this.broken = broken;
  }

  /**
   * Makes {@code /busy}, {@code /held} and {@code /versioned} keep every query for a description
   * until {@link #release()}.
   */
  void hold() {
    gate = new CountDownLatch(1);
  }

  void release() {
    gate.countDown();
  }

  /**
   * Answers with one triple, after the time in the comment {@code # wait 200}, in milliseconds. A
   * query with {@code # fail} fails.
   */
  private void answerSlowly(HttpExchange exchange) throws IOException {
    String query = query(exchange);
    queries.add(query);
    peak.accumulateAndGet(running.incrementAndGet(), Math::max);
    try {
      gate.await();
      Matcher wait = Pattern.compile("# wait (\\d+)").matcher(query);
      if (wait.find()) {
        Thread.sleep(Long.parseLong(wait.group(1)));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      running.decrementAndGet();
    }
    if (broken || query.contains("# fail")) {
      answer(exchange, 500, "text/plain", SECRET.getBytes());
    } else {
      String triple =
          "<https://example.org/a> <https://example.org/ns/b> <https://example.org/c> .";
      answer(exchange, 200, "application/n-triples", triple.getBytes());
    }
  }

  /** How often SPieGeL closed the connection before an answer was complete. */
  int cutOffCount() {
    return cutOff.get();
  }

  /**
   * Answers with as many triples as the number at the end of the resource's URI, or without end if
   * that is zero. A query can ask for other ones, with the comment {@code # from 1 to 60}.
   */
  private void sendNumbers(HttpExchange exchange, String type) throws IOException {
    String query = query(exchange);
    queries.add(query);
    Matcher resource = Pattern.compile("<([^>]*/(\\d+))>").matcher(query);
    Matcher range = Pattern.compile("# from (\\d+) to (\\d+)").matcher(query);
    resource.find();
    boolean ranged = range.find();
    int first = ranged ? Integer.parseInt(range.group(1)) : 1;
    int last = Integer.parseInt(ranged ? range.group(2) : resource.group(2));
    boolean xml = type.endsWith("xml");
    String triple =
        xml
            ? "<rdf:Description rdf:about=\"%s\"><ex:value>%d</ex:value></rdf:Description>\n"
            : "<%s> <https://example.org/ns/value> \"%d\" .\n";
    exchange.getResponseHeaders().add("Content-Type", type);
    exchange.sendResponseHeaders(200, 0);
    try (Writer body = new OutputStreamWriter(exchange.getResponseBody(), StandardCharsets.UTF_8)) {
      if (xml) {
        body.write(
            "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\""
                + " xmlns:ex=\"https://example.org/ns/\">");
      }
      for (int i = first; last == 0 || i <= last; i++) {
        body.write(triple.formatted(resource.group(1), i));
      }
      if (xml) {
        body.write("</rdf:RDF>");
      }
    } catch (IOException e) {
      cutOff.incrementAndGet();
    }
  }

  private void handle(String path, HttpHandler handler) {
    server.createContext(
        path,
        exchange -> {
          try (exchange) {
            handler.handle(exchange);
          }
        });
  }

  private String query(HttpExchange exchange) throws IOException {
    String form =
        "GET".equals(exchange.getRequestMethod())
            ? exchange.getRequestURI().getRawQuery()
            : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    forms.add(form);
    return URLDecoder.decode(
        form.replaceFirst("^(?:.*&)?query=([^&]*).*$", "$1"), StandardCharsets.UTF_8);
  }

  private void runQuery(HttpExchange exchange) throws IOException {
    runQuery(exchange, UnaryOperator.identity());
  }

  /** Runs a query on the data, after a change. What makes the change can also wait. */
  void runQuery(HttpExchange exchange, UnaryOperator<String> change) throws IOException {
    runQuery(exchange, change, data);
  }

  private void runQuery(HttpExchange exchange, UnaryOperator<String> change, Model data)
      throws IOException {
    String query = change.apply(query(exchange));
    queries.add(query);
    MediaType type = preferred(exchange);
    ByteArrayOutputStream result = new ByteArrayOutputStream();
    try (QueryExecution execution = QueryExecutionFactory.create(query, data)) {
      if (execution.getQuery().isSelectType()) {
        ResultSetFormatter.outputAsJSON(result, execution.execSelect());
        answer(exchange, 200, "application/sparql-results+json", result.toByteArray());
        return;
      }
      if (execution.getQuery().isAskType()) {
        ResultSetFormatter.outputAsJSON(result, execution.execAsk());
        answer(exchange, 200, "application/sparql-results+json", result.toByteArray());
        return;
      }
      Model description =
          execution.getQuery().isDescribeType()
              ? execution.execDescribe()
              : execution.execConstruct();
      RDFDataMgr.write(result, description, RDFLanguages.contentTypeToLang(type.toString()));
    } catch (QueryParseException e) {
      answer(exchange, 400, "text/plain", (SECRET + query).getBytes());
      return;
    }
    answer(exchange, 200, type.toString(), result.toByteArray());
  }

  /** The format that the client likes best, as a real store would choose it. */
  private static MediaType preferred(HttpExchange exchange) {
    return MediaType.parseMediaTypes(exchange.getRequestHeaders().getFirst("Accept")).stream()
        .max(Comparator.comparingDouble(MediaType::getQualityValue))
        .map(MediaType::removeQualityValue)
        .orElseThrow();
  }

  static void answer(HttpExchange exchange, int status, String type, byte[] body)
      throws IOException {
    exchange.getResponseHeaders().add("Content-Type", type);
    exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
    exchange.getResponseBody().write(body);
  }

  private static void pause() {
    try {
      Thread.sleep(5_000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
