package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import java.util.List;
import org.springframework.http.MediaType;

/** A format that a client can ask for. */
interface NegotiableFormat {

  /** The value of {@code _format} for this format, such as {@code ttl}. */
  String extension();

  /** Its own media type. */
  MediaType mediaType();

  /** All media types with which a client gets this format. */
  default List<MediaType> acceptedAs() {
    return List.of(mediaType());
  }
}
