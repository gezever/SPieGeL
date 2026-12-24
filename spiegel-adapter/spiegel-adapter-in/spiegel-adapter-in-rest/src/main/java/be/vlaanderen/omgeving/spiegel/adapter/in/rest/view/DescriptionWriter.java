package be.vlaanderen.omgeving.spiegel.adapter.in.rest.view;

import java.io.ByteArrayOutputStream;
import java.util.Optional;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.shared.JenaException;

/** Writes a description in an RDF format. */
public class DescriptionWriter {

  /**
   * Writes a description to memory, so that a failure shows before anything is sent.
   *
   * @return the description in UTF-8, or empty if it cannot be expressed in RDF/XML, for example
   *     because a predicate has no valid XML name
   */
  public Optional<byte[]> write(Graph description, RdfFormat format) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try {
      RDFWriter.source(description).format(format.serialisation()).output(output);
    } catch (JenaException e) {
      if (format == RdfFormat.RDF_XML) {
        return Optional.empty();
      }
      throw e;
    }
    return Optional.of(output.toByteArray());
  }
}
