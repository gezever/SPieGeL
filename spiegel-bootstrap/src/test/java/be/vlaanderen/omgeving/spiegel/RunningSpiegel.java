package be.vlaanderen.omgeving.spiegel;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** SPieGeL itself, started with a configuration on a random port. */
final class RunningSpiegel implements AutoCloseable {

  private static final HttpClient CLIENT =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  private final ConfigurableApplicationContext context;
  private final int port;

  private RunningSpiegel(ConfigurableApplicationContext context) {
    this.context = context;
    this.port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
  }

  /** Starts SPieGeL with a configuration in YAML, as an external file. */
  static RunningSpiegel start(String yaml, String... arguments) {
    return start(new Class<?>[0], yaml, arguments);
  }

  static RunningSpiegel start(Class<?>[] extraSources, String yaml, String... arguments) {
    try {
      Path file = Files.createTempFile("spiegel", ".yml");
      try {
        Files.writeString(file, yaml);
        String[] all =
            Stream.concat(
                    Stream.of(
                        "--server.port=0", "--spring.config.additional-location=" + file.toUri()),
                    Arrays.stream(arguments))
                .toArray(String[]::new);
        return new RunningSpiegel(
            new SpringApplicationBuilder(SpiegelApplication.class).sources(extraSources).run(all));
      } finally {
        Files.delete(file);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Sends a {@code GET}. The headers are names and values in turn. */
  HttpResponse<String> get(String path, String... headers) {
    return send("GET", path, headers);
  }

  HttpResponse<String> send(String method, String path, String... headers) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .method(method, BodyPublishers.noBody());
    if (headers.length > 0) {
      request.headers(headers);
    }
    try {
      return CLIENT.send(request.build(), BodyHandlers.ofString());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Sends a {@code GET} as raw text, for what an HTTP client refuses to send. */
  String raw(String path, String host, String... headerLines) {
    String request =
        "GET %s HTTP/1.1\r\nHost: %s\r\n%sConnection: close\r\n\r\n"
            .formatted(
                path,
                host,
                Stream.of(headerLines).map(line -> line + "\r\n").reduce("", String::concat));
    try (Socket socket = new Socket("127.0.0.1", port)) {
      socket.getOutputStream().write(request.getBytes(StandardCharsets.ISO_8859_1));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  <T> T bean(Class<T> type) {
    return context.getBean(type);
  }

  @Override
  public void close() {
    context.close();
  }
}
