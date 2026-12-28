package be.vlaanderen.omgeving.spiegel.application.port.in;

import org.apache.jena.graph.Graph;

/**
 * The labels of terms, such as properties and classes.
 *
 * @param labels a triple per label: the term, the property that gives it the label, and the text. A
 *     term without a label is not in it
 * @param complete whether the data source has been asked for every term. When it failed, only the
 *     labels that were known are here, and another request can find more
 */
public record FoundLabels(Graph labels, boolean complete) {}
