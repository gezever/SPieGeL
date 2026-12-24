package be.vlaanderen.omgeving.spiegel;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryParseException;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;

/** A SPARQL endpoint that runs the queries it receives with Jena on a graph in memory. */
final class StubStore implements AutoCloseable {

  /** What the store says when it fails. It must never reach a client. */
  static final String SECRET = "Virtuoso 37000 Error SP030: secret-internal-host";

  /** Answers a request in another way than by running the query. */
  interface Behaviour {
    void answer(HttpExchange exchange) throws IOException;
  }

  private final HttpServer server;
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private final Model data;
  private final List<String> queries = new CopyOnWriteArrayList<>();
  private volatile Behaviour behaviour;
  private volatile String failingText;

  StubStore(String turtle) {
    Graph graph = RDFParser.fromString(turtle, Lang.TURTLE).toGraph();
    data = ModelFactory.createModelForGraph(graph);
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(threads);
    server.createContext("/sparql", this::handle);
    server.start();
  }

  String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/sparql";
  }

  /** The queries received since the last {@link #reset()}. */
  List<String> queries() {
    return queries;
  }

  void reset() {
    queries.clear();
    behaviour = null;
    failingText = null;
  }

  void behave(Behaviour behaviour) {
    this.behaviour = behaviour;
  }

  /** Fails for the queries that contain a text, and answers the others. */
  void failFor(String text) {
    failingText = text;
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      String query = URLDecoder.decode(body.substring("query=".length()), StandardCharsets.UTF_8);
      queries.add(query);
      if (behaviour != null) {
        behaviour.answer(exchange);
      } else if (failingText != null && query.contains(failingText)) {
        send(exchange, 500, "text/plain", SECRET);
      } else {
        run(exchange, query);
      }
    }
  }

  private void run(HttpExchange exchange, String query) throws IOException {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (var execution = QueryExecutionFactory.create(query, data)) {
      Model result =
          execution.getQuery().isDescribeType()
              ? execution.execDescribe()
              : execution.execConstruct();
      RDFDataMgr.write(output, result, Lang.NTRIPLES);
    } catch (QueryParseException e) {
      send(exchange, 400, "text/plain", SECRET + e.getMessage());
      return;
    }
    send(exchange, 200, "application/n-triples", output.toString(StandardCharsets.UTF_8));
  }

  static void send(HttpExchange exchange, int status, String contentType, String body)
      throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", contentType);
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  @Override
  public void close() {
    server.stop(0);
    threads.shutdownNow();
  }
}
