package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.ProblemAssert.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Limits behind a reverse proxy that is not configured (feature 002, AC-5.5 and AC-5.10). */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.additional-location=classpath:two-domains.yml",
      "spiegel.defaults.rate-limits.redirect.per-minute=1",
      "spiegel.defaults.rate-limits.redirect.burst=2"
    })
@ExtendWith(OutputCaptureExtension.class)
class UnknownProxyTest {

  private static final String WARNING = "is not a configured proxy";

  @LocalServerPort private int port;

  @Test
  @DisplayName("AC-5.10 one warning, without the address, and all clients count as one")
  void warnsOnce(CapturedOutput output) {
    Http http = new Http(port);
    http.get("/id/a/1");
    assertThat(output).doesNotContain(WARNING);

    // Without the forwarded host name, such a request may well match no domain
    assertProblem(
        http.send("GET", "internal-node", "/id/a/1", "X-Forwarded-For", "192.0.2.1"),
        404,
        "not-found");
    assertThat(output).contains(WARNING);

    assertThat(http.get("/id/a/1", "X-Forwarded-For", "192.0.2.2").statusCode()).isEqualTo(303);
    assertProblem(http.get("/id/a/1", "X-Forwarded-For", "192.0.2.3"), 429, "rate-limited");

    assertThat(output.toString().split(WARNING, -1)).hasSize(2);
    assertThat(output).doesNotContain("192.0.2.", "127.0.0.1");
  }
}
