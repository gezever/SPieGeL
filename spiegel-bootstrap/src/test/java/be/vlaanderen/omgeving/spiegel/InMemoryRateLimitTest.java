package be.vlaanderen.omgeving.spiegel;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.TenantSettings.RateLimit;
import be.vlaanderen.omgeving.spiegel.application.port.out.RateLimitPort.Kind;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** How the requests of a client are counted (feature 002, FR-6). */
class InMemoryRateLimitTest {

  /** The clock may start anywhere, also just before it overflows. */
  private final AtomicLong clock = new AtomicLong(Long.MAX_VALUE - 1_000);

  @Test
  @DisplayName("AC-5.1, AC-5.2 a burst of 10, and after that one request per second")
  void allowsBurstThenSteadyRate() {
    InMemoryRateLimit limits = limits(60, 10, 1);
    assertThat(allowed(limits, "a", 11)).isEqualTo(10);
    assertThat(count(limits, "a")).contains(Duration.ofSeconds(1));

    pass(Duration.ofMillis(400));
    assertThat(count(limits, "a")).contains(Duration.ofMillis(600));
    pass(Duration.ofMillis(600));
    assertThat(allowed(limits, "a", 5)).isEqualTo(1);

    pass(Duration.ofSeconds(3));
    assertThat(allowed(limits, "a", 5)).isEqualTo(3);
  }

  @Test
  @DisplayName("After a long pause, a client has its burst again and no more")
  void restoresBurst() {
    InMemoryRateLimit limits = limits(60, 10, 1);
    allowed(limits, "a", 10);

    pass(Duration.ofHours(5));

    assertThat(allowed(limits, "a", 50)).isEqualTo(10);
  }

  @Test
  @DisplayName("Requests that are refused do not make a client wait longer")
  void doesNotCountRefusals() {
    InMemoryRateLimit limits = limits(60, 1, 1);
    allowed(limits, "a", 1_000);

    pass(Duration.ofSeconds(1));

    assertThat(count(limits, "a")).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "600, 90, 3, 200, 30",
    "600, 100, 1, 600, 100",
    "10, 10, 3, 3, 3",
    "2, 2, 5, 1, 1",
  })
  @DisplayName("AC-5.8 a node has its share of the limit, and at least one request per minute")
  void dividesByNodes(int perMinute, int burst, int nodes, int ownPerMinute, int ownBurst) {
    InMemoryRateLimit limits = limits(perMinute, burst, nodes);
    assertThat(allowed(limits, "a", 1_000)).isEqualTo(ownBurst);

    // For a minute, always as soon as it is allowed
    long end = clock.get() + Duration.ofMinutes(1).toNanos();
    int allowed = 0;
    while (true) {
      pass(count(limits, "a").orElseThrow());
      if (clock.get() - end > 0) {
        break;
      }
      assertThat(count(limits, "a")).isEmpty();
      allowed++;
    }
    assertThat(allowed).isEqualTo(ownPerMinute);
  }

  @Test
  @DisplayName("AC-5.4 every domain and every kind has its own limit")
  void countsApart() {
    InMemoryRateLimit limits =
        new InMemoryRateLimit(
            Map.of("one", settings(1, 1, 2), "two", settings(1, 3, 4)), 1, clock::get);

    assertThat(allowed(limits, "a", "one", Kind.DOCUMENT)).isEqualTo(1);
    assertThat(allowed(limits, "a", "one", Kind.REDIRECT)).isEqualTo(2);
    assertThat(allowed(limits, "a", "two", Kind.DOCUMENT)).isEqualTo(3);
    assertThat(allowed(limits, "a", "two", Kind.REDIRECT)).isEqualTo(4);
    assertThat(allowed(limits, "b", "one", Kind.DOCUMENT)).isEqualTo(1);
  }

  @Test
  @DisplayName("Requests at the same time are all counted")
  void countsSimultaneousRequests() {
    InMemoryRateLimit limits = limits(1, 500, 1);

    var requests =
        IntStream.range(0, 2_000)
            .mapToObj(
                i ->
                    CompletableFuture.supplyAsync(
                        () -> count(limits, "a").isEmpty(), Thread::startVirtualThread))
            .toList();

    assertThat(requests.stream().filter(CompletableFuture::join)).hasSize(500);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, Integer.MAX_VALUE})
  @DisplayName("The largest numbers do not overflow")
  void handlesLargestNumbers(int perMinute) {
    InMemoryRateLimit limits = limits(perMinute, Integer.MAX_VALUE, 1);

    assertThat(allowed(limits, "a", 10_000)).isEqualTo(10_000);
    pass(Duration.ofDays(400));
    assertThat(allowed(limits, "a", 10_000)).isEqualTo(10_000);
  }

  @Test
  @DisplayName("ADR 0018 a client is forgotten within minutes, and at once when nothing is left")
  void forgetsClients() {
    InMemoryRateLimit quick = limits(60, 10, 1);
    allowed(quick, "a", 5);
    assertThat(quick.clientCount()).isEqualTo(1);
    pass(Duration.ofSeconds(8));
    assertThat(quick.clientCount()).isZero();

    InMemoryRateLimit slow = limits(1, 1_000, 1);
    allowed(slow, "a", 1_000);
    pass(Duration.ofMinutes(9));
    assertThat(slow.clientCount()).isEqualTo(1);
    pass(Duration.ofMinutes(3));
    assertThat(slow.clientCount()).isZero();
  }

  @Test
  @DisplayName("A million clients do not fill the memory")
  void boundsClients() {
    InMemoryRateLimit limits = limits(1, 10, 1);

    for (int i = 0; i < 1_000_000; i++) {
      count(limits, "client " + i);
    }

    assertThat(limits.clientCount()).isBetween(1L, 100_000L);
  }

  private InMemoryRateLimit limits(int perMinute, int burst, int nodes) {
    return new InMemoryRateLimit(
        Map.of("one", settings(perMinute, burst, burst)), nodes, clock::get);
  }

  private static TenantSettings settings(int perMinute, int document, int redirect) {
    return new TenantSettings(
        Duration.ofMinutes(1),
        null,
        new RateLimit(perMinute, document),
        new RateLimit(perMinute, redirect),
        new RateLimit(perMinute, redirect));
  }

  private void pass(Duration time) {
    clock.addAndGet(time.toNanos());
  }

  private static Optional<Duration> count(InMemoryRateLimit limits, String client) {
    return limits.count(client, "one", Kind.DOCUMENT);
  }

  private static long allowed(InMemoryRateLimit limits, String client, int requests) {
    return IntStream.range(0, requests).filter(i -> count(limits, client).isEmpty()).count();
  }

  private static long allowed(InMemoryRateLimit limits, String client, String tenant, Kind kind) {
    return IntStream.range(0, 10).filter(i -> limits.count(client, tenant, kind).isEmpty()).count();
  }
}
