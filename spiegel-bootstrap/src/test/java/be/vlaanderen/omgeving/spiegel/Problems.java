package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

/** What every problem has to look like (AC-4.1). */
final class Problems {

  private Problems() {}

  static void assertProblem(HttpResponse<String> response, int status, String type) {
    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(response.headers().allValues("Access-Control-Allow-Origin")).containsExactly("*");
    assertThat(response.headers().firstValue("Cache-Control"))
        .isEqualTo(status >= 500 ? java.util.Optional.of("no-store") : java.util.Optional.empty());
    assertThat(response.body())
        .contains("\"type\":\"https://w3id.org/spiegel/problem/" + type + "\"")
        .contains("\"status\":" + status)
        .contains("\"title\":\"")
        .containsPattern("\"instance\":\"urn:uuid:[0-9a-f-]{36}\"")
        .doesNotContain("Exception");
  }

  /** The request identifier of a problem. */
  static String instance(HttpResponse<String> response) {
    return response.body().replaceAll("(?s).*urn:uuid:([0-9a-f-]{36}).*", "$1");
  }
}
