package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdWriter;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.shared.JenaException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/**
 * Writes graphs in the RDF formats of a tenant.
 *
 * @param jsonLd the writer with the context of the tenant
 * @param maxRepeated the number of triples from which JSON-LD writes no node more than once
 */
record GraphWriter(JsonLdWriter jsonLd, int maxRepeated) {

  private static final String CONTEXT_RELATION = "http://www.w3.org/ns/json-ld#context";

  /**
   * Writes a graph.
   *
   * @param first the URIs of what comes first in JSON-LD
   * @param apart how the URIs begin of resources that are never nested in JSON-LD, or {@code null}
   * @param format any but HTML
   * @return the document, or {@code null} if the format cannot express the graph
   */
  byte[] write(Graph graph, List<String> first, String apart, Format format) {
    try {
      if (format == Format.JSON_LD) {
        return jsonLd.write(graph, first, apart, maxRepeated);
      }
      if (format == Format.JSON) {
        return jsonLd.writeJson(graph, first, apart, maxRepeated);
      }
      ByteArrayOutputStream body = new ByteArrayOutputStream();
      RDFWriter.source(graph).format(format.writer()).output(body);
      return body.toByteArray();
    } catch (JenaException e) {
      return switch (format) {
        case RDF_XML, JSON_LD, JSON -> null;
        case HTML, TURTLE, N_TRIPLES, RDF_JSON -> throw e;
      };
    }
  }

  /** Says where the context is, for JSON, which does not say so itself. */
  void addContextLink(ResponseEntity.BodyBuilder response, Format format) {
    if (format == Format.JSON) {
      response.header(
          HttpHeaders.LINK,
          "<%s>; rel=\"%s\"; type=\"%s\""
              .formatted(jsonLd.contextUrl(), CONTEXT_RELATION, Format.JSON_LD.mediaType()));
    }
  }
}
