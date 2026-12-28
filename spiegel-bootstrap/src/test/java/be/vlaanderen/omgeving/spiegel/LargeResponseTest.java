package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.Http.HOST;
import static be.vlaanderen.omgeving.spiegel.Http.header;
import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

/** Clients that read slowly (plan of feature 002, choice 20). */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.config.additional-location=classpath:large.yml")
@ExtendWith(OutputCaptureExtension.class)
class LargeResponseTest {

  private static final StubSparqlEndpoint STORE = new StubSparqlEndpoint();

  @LocalServerPort private int port;

  @Autowired
  @Qualifier("largeResponses")
  private Object largeResponses;

  @DynamicPropertySource
  static void store(DynamicPropertyRegistry registry) {
    registry.add("stub.base", STORE::base);
  }

  @Test
  @DisplayName("A response counts until it has been read, and then makes room for others")
  void boundsWhatSlowClientsHold(CapturedOutput output) throws IOException {
    Http http = new Http(port);
    int size = http.get("/large/1.nt").body().length();
    assertThat(size).isGreaterThan(10_000_000);
    ReflectionTestUtils.setField(largeResponses, "room", size + size / 2);

    try (Socket slow = new Socket()) {
      slow.setReceiveBufferSize(4_096);
      slow.connect(new InetSocketAddress("localhost", port));
      slow.getOutputStream()
          .write(
              ("GET /large/1.nt HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n")
                  .getBytes(StandardCharsets.US_ASCII));
      assertThat(slow.getInputStream().read()).isEqualTo('H');

      var refused = http.get("/large/1.nt");
      assertProblem(refused, 503, "overloaded");
      assertThat(header(refused, "Retry-After")).isEqualTo("2");
      assertThat(header(refused, "Cache-Control")).isEqualTo("no-store");
      assertThat(http.get("/small/1.nt").statusCode()).isEqualTo(200);
    }

    await().until(() -> http.get("/large/1.nt").statusCode() == 200);
    assertThat(http.get("/large/1.nt").statusCode()).isEqualTo(200);
    // A client that goes away is no failure
    assertThat(output).doesNotContain("\"WARN\"", "AsyncRequestNotUsable", "Broken pipe");
  }
}
