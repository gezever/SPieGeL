package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import be.vlaanderen.omgeving.spiegel.model.SpResource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import org.springframework.http.ETag;

/** Makes the entity tag of a description, or of a page of a list, in a format (ADR 0020). */
final class EntityTag {

  /** Enough to tell all descriptions apart: 96 bits, which make 16 characters. */
  private static final int LENGTH = 12;

  private EntityTag() {}

  /**
   * Returns a weak tag, because two nodes can write the same graph in another order. It is a hash,
   * so that it does not show the version.
   *
   * @param level the access level of the description, which is not the same at every level
   * @param part what of the resource it is: the name of a profile, or the URI of a page
   * @param pageVersion the version of what only HTML shows, such as labels from files
   */
  static ETag of(
      String version,
      AccessLevel level,
      SpResource resource,
      String part,
      Format format,
      String pageVersion) {
    // The version is the only part that can hold a line break, so it comes last.
    String parts =
        String.join(
            "\n",
            // Nothing for the public level, so that its tags stay as they were
            (level == AccessLevel.PUBLIC ? "" : level.id() + "\n")
                + format.mediaType()
                + (format == Format.HTML ? " " + pageVersion : ""),
            part,
            resource.uri(),
            resource.documentUri()
                // Nothing if it is the same, so that most tags do not depend on it
                + (resource.documentInData().equals(resource.documentUri())
                    ? ""
                    : " " + resource.documentInData()),
            version);
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(parts.getBytes(StandardCharsets.UTF_8));
      return new ETag(Base64.getUrlEncoder().encodeToString(Arrays.copyOf(hash, LENGTH)), true);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e); // every Java platform has it
    }
  }
}
