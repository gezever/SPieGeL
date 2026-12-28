package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.system.ErrorHandlerFactory;

/** Reads the files with labels for properties and classes of other vocabularies (ADR 0021). */
public final class LabelFiles {

  private static final String EXTENSION = ".ttl";

  /** There are no labels. */
  public static final Graph NONE = Graph.emptyGraph;

  private LabelFiles() {}

  /**
   * Reads label files. Everything in them but labels is ignored.
   *
   * @param files the content of each file, by its name
   * @param violations gets everything that is wrong
   * @return a triple per label
   */
  public static Graph read(Map<String, String> files, Consumer<String> violations) {
    Graph labels = GraphMemFactory.createDefaultGraphSameTerm();
    if (files.isEmpty()) {
      violations.accept("there is no label file");
    }
    new TreeMap<>(files)
        .forEach(
            (name, text) -> {
              if (!name.endsWith(EXTENSION)) {
                violations.accept(name + ": the name does not end in " + EXTENSION);
                return;
              }
              try {
                parse(text).find().filterKeep(LabelFiles::isLabel).forEachRemaining(labels::add);
              } catch (RuntimeException e) {
                violations.accept(name + ": not Turtle: " + e.getMessage());
              }
            });
    return labels;
  }

  private static Graph parse(String text) {
    Graph graph = GraphMemFactory.createDefaultGraphSameTerm();
    RDFParser.fromString(text, Lang.TURTLE)
        .errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError())
        .parse(graph);
    return graph;
  }

  private static boolean isLabel(Triple triple) {
    return triple.getSubject().isURI()
        && triple.getObject().isLiteral()
        && Labels.KINDS.contains(triple.getPredicate());
  }
}
