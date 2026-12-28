package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import org.apache.jena.riot.RDFFormat;
import org.springframework.http.MediaType;

/** The RDF formats in which SPieGeL describes a resource, in its order of preference (FR-3). */
enum RdfFormat {
  TURTLE("Turtle", "ttl", "text/turtle", RDFFormat.TURTLE_PRETTY),
  // Without a writer, because Jena does not write it
  JSON_LD("JSON-LD", "jsonld", "application/ld+json", null),
  N_TRIPLES("N-Triples", "nt", "application/n-triples", RDFFormat.NTRIPLES),
  // Plain, because the pretty writer is slow for a large description
  RDF_XML("RDF/XML", "rdf", "application/rdf+xml", RDFFormat.RDFXML_PLAIN),
  RDF_JSON("RDF/JSON", "rj", "application/rdf+json", RDFFormat.RDFJSON);

  private final String label;
  private final String extension;
  private final MediaType mediaType;
  private final RDFFormat writer;

  RdfFormat(String label, String extension, String mediaType, RDFFormat writer) {
    this.label = label;
    this.extension = extension;
    this.mediaType = MediaType.parseMediaType(mediaType);
    this.writer = writer;
  }

  /** The format of a media type that {@link FormatNegotiation} has chosen. */
  static RdfFormat of(MediaType mediaType) {
    for (RdfFormat format : values()) {
      if (format.mediaType.equals(mediaType)) {
        return format;
      }
    }
    throw new IllegalArgumentException("No RDF format for " + mediaType);
  }

  /** The name of this format, for people. */
  String label() {
    return label;
  }

  /** The value of {@code _format} for this format, such as {@code ttl}. */
  String extension() {
    return extension;
  }

  /** What a URL ends in to ask for this format, such as {@code .ttl}. */
  String suffix() {
    return "." + extension;
  }

  MediaType mediaType() {
    return mediaType;
  }

  /** The format for Jena's writer, or {@code null} for JSON-LD, which SPieGeL writes itself. */
  RDFFormat writer() {
    return writer;
  }
}
