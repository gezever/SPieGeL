package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.TenantConfiguration;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Pages;
import java.util.Arrays;
import java.util.List;
import org.apache.jena.riot.RDFFormat;
import org.springframework.http.MediaType;

/** The formats in which SPieGeL describes a resource, in its order of preference. */
enum Format {
  // Without a writer, because it is a page and not only the data
  HTML("HTML", "html", "text/html", null),
  TURTLE("Turtle", "ttl", "text/turtle", RDFFormat.TURTLE_PRETTY),
  // Without a writer, because Jena does not write it
  JSON_LD("JSON-LD", "jsonld", "application/ld+json", null),
  // The same document, for clients that do not know JSON-LD
  JSON("JSON", "json", "application/json", null),
  N_TRIPLES("N-Triples", "nt", "application/n-triples", RDFFormat.NTRIPLES),
  // Plain, because the pretty writer is slow for a large description
  RDF_XML("RDF/XML", "rdf", "application/rdf+xml", RDFFormat.RDFXML_PLAIN),
  RDF_JSON("RDF/JSON", "rj", "application/rdf+json", RDFFormat.RDFJSON);

  private final String label;
  private final String extension;
  private final MediaType mediaType;
  private final RDFFormat writer;

  Format(String label, String extension, String mediaType, RDFFormat writer) {
    this.label = label;
    this.extension = extension;
    this.mediaType = MediaType.parseMediaType(mediaType);
    this.writer = writer;
  }

  /**
   * The formats that a tenant offers, in the order of preference. JSON needs a context: without
   * one, its names would be those of whoever made the data.
   */
  static List<Format> of(TenantConfiguration tenant) {
    return Arrays.stream(values())
        .filter(format -> format != JSON || tenant.contexts() != null)
        .toList();
  }

  /** The format of a media type that {@link FormatNegotiation} has chosen. */
  static Format of(MediaType mediaType) {
    for (Format format : values()) {
      if (format.mediaType.equals(mediaType)) {
        return format;
      }
    }
    throw new IllegalArgumentException("No format for " + mediaType);
  }

  /** The format with a value of {@code _format}, or {@code null}. */
  static Format ofExtension(String extension) {
    return Arrays.stream(values())
        .filter(format -> format.extension.equals(extension))
        .findFirst()
        .orElse(null);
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

  /** The media type as it is in a response. */
  MediaType contentType() {
    return this == HTML ? Pages.CONTENT_TYPE : mediaType;
  }

  /** Whether this is the document that JSON-LD cannot always express. */
  boolean isJsonLd() {
    return this == JSON_LD || this == JSON;
  }

  /**
   * The format for Jena's writer, or {@code null} for HTML, JSON-LD and JSON, which SPieGeL writes
   * itself.
   */
  RDFFormat writer() {
    return writer;
  }
}
