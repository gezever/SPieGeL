package be.vlaanderen.omgeving.spiegel.adapter.in.rest.view;

import java.util.Arrays;
import java.util.Optional;
import org.apache.jena.riot.RDFFormat;
import org.springframework.http.MediaType;

/** The RDF formats of a description, in SPieGeL's order of preference (FR-CN-08). */
public enum RdfFormat {
  TURTLE("ttl", "text/turtle", RDFFormat.TURTLE_PRETTY),
  JSON_LD("jsonld", "application/ld+json", RDFFormat.JSONLD11_PRETTY),
  N_TRIPLES("nt", "application/n-triples", RDFFormat.NTRIPLES_UTF8),
  // The plain writer, because the pretty one restructures the description.
  RDF_XML("rdf", "application/rdf+xml", RDFFormat.RDFXML_PLAIN),
  RDF_JSON("rj", "application/rdf+json", RDFFormat.RDFJSON);

  private final String extension;
  private final MediaType mediaType;
  private final RDFFormat serialisation;

  RdfFormat(String extension, String mediaType, RDFFormat serialisation) {
    this.extension = extension;
    this.mediaType = MediaType.parseMediaType(mediaType);
    this.serialisation = serialisation;
  }

  /** The value of {@code _format} that asks for this format, such as {@code ttl}. */
  public String extension() {
    return extension;
  }

  /** The suffix of a URL in this format, such as {@code .ttl}. */
  public String suffix() {
    return "." + extension;
  }

  public MediaType mediaType() {
    return mediaType;
  }

  RDFFormat serialisation() {
    return serialisation;
  }

  /** Finds the format whose suffix a path ends in. */
  public static Optional<RdfFormat> ofSuffix(String path) {
    return Arrays.stream(values()).filter(format -> path.endsWith(format.suffix())).findFirst();
  }

  static Optional<RdfFormat> ofExtension(String extension) {
    return Arrays.stream(values()).filter(format -> format.extension.equals(extension)).findFirst();
  }

  /** Finds the format with a media type. */
  public static Optional<RdfFormat> ofMediaType(MediaType mediaType) {
    return Arrays.stream(values()).filter(format -> format.mediaType.equals(mediaType)).findFirst();
  }
}
