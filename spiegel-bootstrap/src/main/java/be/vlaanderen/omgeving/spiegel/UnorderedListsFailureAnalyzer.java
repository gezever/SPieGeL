package be.vlaanderen.omgeving.spiegel;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Has Spring Boot report the problem and what to do about it, instead of a stack trace. */
final class UnorderedListsFailureAnalyzer extends AbstractFailureAnalyzer<UnorderedListsException> {

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, UnorderedListsException cause) {
    return new FailureAnalysis(
        cause.getMessage(),
        "Let the data source sort text by character code, or remove the large properties of the"
            + " endpoints that read from it ('large-properties: []').",
        cause);
  }
}
