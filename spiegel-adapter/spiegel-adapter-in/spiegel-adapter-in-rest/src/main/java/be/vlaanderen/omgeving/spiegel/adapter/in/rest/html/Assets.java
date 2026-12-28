package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PathTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.http.MediaType;

/**
 * The files that the pages of every tenant use. Their names hold a hash of their content, so that a
 * browser can keep them (FR-5 of feature 005).
 */
public final class Assets {

  /** The first segment of the path of every file, which no endpoint can have. */
  public static final String FOLDER = "assets";

  /** Where the files are, below the base of each tenant. */
  public static final PathTemplate PATH = PathTemplate.parse("/" + FOLDER + "/{file}");

  /**
   * @param name the last segment of its URL
   */
  public record Asset(String name, MediaType type, byte[] content) {}

  private static final Asset STYLESHEET = read("spiegel", "css", MediaType.valueOf("text/css"));
  private static final Asset ICON = read("spiegel", "svg", MediaType.valueOf("image/svg+xml"));

  private static final Map<String, Asset> BY_NAME =
      Map.of(STYLESHEET.name(), STYLESHEET, ICON.name(), ICON);

  private Assets() {}

  /** The file with a name, or {@code null} if there is none. */
  public static Asset find(String name) {
    return BY_NAME.get(name);
  }

  static String stylesheet(URI base) {
    return url(base, STYLESHEET);
  }

  static String icon(URI base) {
    return url(base, ICON);
  }

  /** Without the host, so that a page finds its files wherever it is shown. */
  private static String url(URI base, Asset asset) {
    return base.getRawPath() + "/" + FOLDER + "/" + asset.name();
  }

  private static Asset read(String name, String extension, MediaType type) {
    try (InputStream in = Assets.class.getResourceAsStream(name + "." + extension)) {
      byte[] content = in.readAllBytes();
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(content);
      String version = HexFormat.of().formatHex(hash, 0, 8);
      return new Asset(name + "-" + version + "." + extension, type, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e); // every Java platform has it
    }
  }
}
