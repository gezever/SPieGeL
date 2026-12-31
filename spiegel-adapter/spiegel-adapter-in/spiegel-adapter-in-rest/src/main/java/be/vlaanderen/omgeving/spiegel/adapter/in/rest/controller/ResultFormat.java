package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.model.QueryForm;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.MediaType;

/** The formats for the result of a {@code SELECT} or {@code ASK}, in the order of preference. */
enum ResultFormat implements NegotiableFormat {
  JSON("json", "application/sparql-results+json"),
  XML("xml", "application/sparql-results+xml"),
  CSV("csv", "text/csv"),
  TSV("tsv", "text/tab-separated-values");

  private final String extension;
  private final MediaType mediaType;

  ResultFormat(String extension, String mediaType) {
    this.extension = extension;
    this.mediaType = MediaType.parseMediaType(mediaType);
  }

  /** The formats that can express the result of a query. There is no CSV for a truth value. */
  static List<ResultFormat> of(QueryForm form) {
    return form == QueryForm.ASK ? List.of(JSON, XML) : List.of(values());
  }

  @Override
  public String extension() {
    return extension;
  }

  @Override
  public MediaType mediaType() {
    return mediaType;
  }

  @Override
  public List<MediaType> acceptedAs() {
    return this == JSON ? List.of(mediaType, MediaType.APPLICATION_JSON) : List.of(mediaType);
  }

  /** The media type as it is in a response. The other two say in the document what they are in. */
  MediaType contentType() {
    return this == CSV || this == TSV
        ? new MediaType(mediaType, StandardCharsets.UTF_8)
        : mediaType;
  }
}
