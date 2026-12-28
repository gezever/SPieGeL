package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** How large responses share the memory (plan of feature 002, choice 20). */
class LargeResponsesTest {

  private static final int BIG = LargeResponses.LARGE_BODY;

  private final LargeResponses responses = new LargeResponses(3L * BIG);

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
}
