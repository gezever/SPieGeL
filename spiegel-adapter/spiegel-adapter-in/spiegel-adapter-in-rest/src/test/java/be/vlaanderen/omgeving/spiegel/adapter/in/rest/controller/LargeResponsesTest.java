package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * How large responses share the processors and the memory (plan of feature 002, choices 19, 20).
 */
class LargeResponsesTest {

  private static final int BIG = LargeResponses.LARGE_BODY;

  private final LargeResponses responses = new LargeResponses(1, 3L * BIG);

  @Test
  @DisplayName("Large JSON-LD waits for its turn; other formats and small descriptions do not")
  void writesInTurn() {
    CountDownLatch writing = new CountDownLatch(1);
    CountDownLatch end = new CountDownLatch(1);
    var first =
        CompletableFuture.supplyAsync(
            () ->
                write(
                    RdfFormat.JSON_LD,
                    5_000,
                    () -> {
                      writing.countDown();
                      await(end);
                    }));
    await(writing);

    assertThat(write(RdfFormat.TURTLE, 5_000, () -> {})).isEmpty();
    assertThat(write(RdfFormat.JSON_LD, LargeResponses.LARGE_GRAPH, () -> {})).isEmpty();
    assertThatThrownBy(() -> write(RdfFormat.JSON_LD, 5_000, () -> {}))
        .isInstanceOf(RetryLaterException.class);

    end.countDown();
    first.join();
    assertThat(write(RdfFormat.JSON_LD, 5_000, () -> {})).isEmpty();
  }

  @Test
  @DisplayName("A turn comes back when writing fails")
  void givesTurnBack() {
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(
              () ->
                  write(
                      RdfFormat.JSON_LD,
                      5_000,
                      () -> {
                        throw new UnsupportedOperationException();
                      }))
          .isInstanceOf(UnsupportedOperationException.class);
    }
  }

  @Test
  @DisplayName("Large responses are refused when there is no room, small ones never")
  void boundsMemory() {
    var first = hold(BIG);
    hold(2 * BIG);

    assertThatThrownBy(() -> hold(BIG)).isInstanceOf(RetryLaterException.class);
    assertThatCode(() -> hold(BIG - 1)).doesNotThrowAnyException();

    responses.afterCompletion(first, null, null, null);
    responses.afterCompletion(first, null, null, null); // counts once
    hold(BIG);
    assertThatThrownBy(() -> hold(BIG)).isInstanceOf(RetryLaterException.class);
  }

  @Test
  @DisplayName("A response that is larger than all the room is sent when it is the only one")
  void allowsOneHugeResponse() {
    var huge = hold(10 * BIG);
    assertThatThrownBy(() -> hold(BIG)).isInstanceOf(RetryLaterException.class);

    responses.afterCompletion(huge, null, null, null);
    hold(BIG);
    assertThatThrownBy(() -> hold(10 * BIG)).isInstanceOf(RetryLaterException.class);
  }

  private MockHttpServletRequest hold(int bytes) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    responses.hold(request, new byte[bytes]);
    return request;
  }

  private byte[] write(RdfFormat format, int triples, Runnable writer) {
    return responses.write(
        format,
        triples,
        () -> {
          writer.run();
          return new byte[0];
        });
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }
}
