package be.vlaanderen.omgeving.spiegel;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Has Spring Boot report the problem and what to do about it, instead of a stack trace. */
final class IgnoredAccountsFailureAnalyzer
    extends AbstractFailureAnalyzer<IgnoredAccountsException> {

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, IgnoredAccountsException cause) {
    return new FailureAnalysis(
        cause.getMessage(),
        "Use the address at which the data source asks for an account, which is '/sparql-auth' and"
            + " not '/sparql' for Virtuoso, or give each level an address of its own"
            + " ('levels.<level>.url').",
        cause);
  }
}
