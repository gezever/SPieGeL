package be.vlaanderen.omgeving.spiegel;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Sends requests to the SPieGeL under test, as a client or a reverse proxy would. Redirects are not
 * followed.
 */
record Http(int port) {

  /** The host name of the domain {@code example} in the test configurations. */
  static final String HOST = "data.example.org";

  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  /** A {@code GET} for a path on {@link #HOST}, with extra headers as names and values. */
  HttpResponse<String> get(String path, String... headers) {
    return send("GET", HOST, path, headers);
  }

  /** Sends a request. It asks for Turtle, unless the headers say what it accepts. */
  HttpResponse<String> send(String method, String host, String path, String... headers) {
    if (List.of(headers).contains("Accept")) {
      return exchange(method, host, path, headers);
    }
    List<String> all = new ArrayList<>(List.of(headers));
    all.addAll(List.of("Accept", "text/turtle"));
    return exchange(method, host, path, all.toArray(String[]::new));
  }

  /** What Firefox sends. Other browsers name more types, but also HTML before all others. */
  static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

  /** A {@code GET} as a browser does it. */
  HttpResponse<String> browse(String path) {
    return get(path, "Accept", BROWSER);
  }

  /** Sends a request with these headers only. */
  HttpResponse<String> exchange(String method, String host, String path, String... headers) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .method(method, HttpRequest.BodyPublishers.noBody())
            .header("Host", host);
    if (headers.length > 0) {
      request.headers(headers);
    }
    return send(request.build());
  }

  private static HttpResponse<String> send(HttpRequest request) {
    // Another program can have the same port on IPv4 only, and never answer
    HttpRequest limited =
        HttpRequest.newBuilder(request, (name, value) -> true).timeout(TIMEOUT).build();
    try {
      return CLIENT.send(limited, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** A {@code POST} on {@link #HOST}. Without a type, the header is left out. */
  HttpResponse<String> post(String path, String type, String body, String... headers) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .header("Host", HOST);
    if (type != null) {
      request.header("Content-Type", type);
    }
    if (headers.length > 0) {
      request.headers(headers);
    }
    return send(request.build());
  }

  /** The whole response to a path that Java's HTTP client would refuse to send. */
  String raw(String path) throws IOException {
    return rawRequest("GET " + path + " HTTP/1.1");
  }

  /** The whole response to a request line and headers, sent as they are. */
  String rawRequest(String... lines) throws IOException {
    try (Socket socket = new Socket("localhost", port)) {
      String request =
          String.join("\r\n", lines) + "\r\nHost: " + HOST + "\r\nConnection: close\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static String header(HttpResponse<?> response, String name) {
    return response.headers().firstValue(name).orElse(null);
  }
}
