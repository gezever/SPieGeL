package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import java.util.ArrayList;
import java.util.List;

/** Stands in for the proxy that has the public address of a test environment, in a browser. */
final class PublicAddress {

  static final String HERE = "https://test.example.org";

  private final int port;
  private final List<String> elsewhere = new ArrayList<>();

  private PublicAddress(int port) {
    this.port = port;
  }

  /** Sends what a page asks at the public address to SPieGeL, and stops everything else. */
  static PublicAddress of(Page page, int port) {
    PublicAddress address = new PublicAddress(port);
    page.route("**/*", address::answer);
    return address;
  }

  /** What was asked of other hosts. */
  List<String> elsewhere() {
    return elsewhere;
  }

  private void answer(Route route) {
    String url = route.request().url();
    if (url.startsWith(HERE + "/")) {
      APIResponse response = fetch(route, url);
      if (response.status() == 303) {
        // Playwright would send the browser to the real host
        response = fetch(route, response.headers().get("location"));
      }
      route.fulfill(new Route.FulfillOptions().setResponse(response));
    } else {
      elsewhere.add(url);
      route.abort();
    }
  }

  private APIResponse fetch(Route route, String url) {
    assertThat(url).startsWith(HERE + "/");
    String inside = "http://localhost:" + port + "/with" + url.substring(HERE.length());
    return route.fetch(new Route.FetchOptions().setUrl(inside).setMaxRedirects(0));
  }
}
