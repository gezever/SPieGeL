package be.vlaanderen.omgeving.spiegel.application.port.in;

import be.vlaanderen.omgeving.spiegel.model.UserContext;
import java.util.SequencedSet;

/** Finds what terms are called, for formats that people read (ADR 0021). */
public interface GetLabelsUseCase {

  /** The highest number of terms for which labels are found at once. */
  int MAX_TERMS = 500;

  /**
   * Finds the labels of terms in the data source of an endpoint. Labels are an aid: when the data
   * source fails, this does not.
   *
   * @param userContext the caller
   * @param endpoint the key of the endpoint whose data uses the terms
   * @param terms the IRIs of the terms. Those after the first {@link #MAX_TERMS} are ignored
   */
  FoundLabels getLabels(UserContext userContext, String endpoint, SequencedSet<String> terms);
}
