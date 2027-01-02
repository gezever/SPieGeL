package be.vlaanderen.omgeving.spiegel.application.port.out;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.exception.SourceFailedException;
import java.util.Collection;
import org.apache.jena.graph.Graph;

/** Reads the labels of terms, such as properties and classes, from a data source. */
public interface LabelRepository {

  /**
   * Finds labels.
   *
   * @param level the level at which to read. It is one that the data source has; for any other, an
   *     implementation fails
   * @param endpoint the key of the endpoint whose data source is asked
   * @param terms the IRIs of the terms; at least one
   * @return a triple per label: the term, the property that gives it the label, and the text
   * @throws SourceFailedException if the data source fails, is too slow, already runs too many
   *     queries, or has too many labels to read. An answer is never a part of the labels
   */
  Graph findLabels(AccessLevel level, String endpoint, Collection<String> terms);
}
