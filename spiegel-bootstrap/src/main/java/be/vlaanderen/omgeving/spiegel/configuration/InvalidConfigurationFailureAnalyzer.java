package be.vlaanderen.omgeving.spiegel.configuration;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Shows every violation of the configuration on a line of its own, without a stack trace. */
class InvalidConfigurationFailureAnalyzer
    extends AbstractFailureAnalyzer<InvalidConfigurationException> {

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, InvalidConfigurationException cause) {
    return new FailureAnalysis(
        "The configuration of SPieGeL is not valid:\n\n  - "
            + String.join("\n  - ", cause.violations()),
        "Correct the configuration under 'spiegel'.",
        cause);
  }
}
