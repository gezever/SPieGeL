package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import java.util.List;
import org.springframework.http.ETag;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * The versions that a client already has.
 *
 * @param tags the tags that could be read; what is no tag is ignored
 */
record IfNoneMatch(List<ETag> tags) {

  static IfNoneMatch of(NativeWebRequest request) {
    String[] values = request.getHeaderValues(HttpHeaders.IF_NONE_MATCH);
    return new IfNoneMatch(values == null ? List.of() : ETag.parse(String.join(", ", values)));
  }

  boolean isEmpty() {
    return tags.isEmpty();
  }

  /** Whether the client has a version, and any will do. That is so if the resource exists. */
  boolean isAny() {
    return tags.stream().anyMatch(ETag::isWildcard);
  }

  boolean contains(ETag tag) {
    return tags.stream().anyMatch(own -> !own.isWildcard() && own.compare(tag, false));
  }
}
