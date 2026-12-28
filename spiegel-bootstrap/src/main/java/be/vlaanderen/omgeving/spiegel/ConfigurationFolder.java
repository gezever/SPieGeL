package be.vlaanderen.omgeving.spiegel;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** Reads the files in a folder of the configuration, on disk or on the class path. */
final class ConfigurationFolder {

  private ConfigurationFolder() {}

  /** Whether a location is one that is allowed. Nothing is read over a network (NFR-SEC-06). */
  static boolean isLocation(String location) {
    return location.startsWith("file:") || location.startsWith("classpath:");
  }

  /**
   * Reads all files in a folder, except hidden ones. Kubernetes puts a hidden folder next to the
   * files of a ConfigMap. A file that cannot be read is never skipped, because an older JSON-LD
   * context would then silently come into use, or a label would be missing.
   *
   * @param folder a location for which {@link #isLocation} holds
   * @return the content of each file, by its name; none if the folder does not exist
   * @throws IOException if a file cannot be read, with a message that names it
   */
  static Map<String, String> read(String folder) throws IOException {
    Map<String, String> files = new HashMap<>();
    String pattern = folder + (folder.endsWith("/") ? "*" : "/*");
    Resource[] found;
    try {
      found = new PathMatchingResourcePatternResolver().getResources(pattern);
    } catch (FileNotFoundException e) {
      return files; // for a folder on the class path; one on disk gives an empty result
    }
    for (Resource file : found) {
      String name = file.getFilename();
      if (name != null && !name.isEmpty() && !name.startsWith(".") && !isFolder(file)) {
        files.put(name, read(name, file));
      }
    }
    return files;
  }

  private static boolean isFolder(Resource file) throws IOException {
    return file.isFile() ? file.getFile().isDirectory() : file.getURL().getPath().endsWith("/");
  }

  private static String read(String name, Resource file) throws IOException {
    byte[] content;
    try {
      content = file.getContentAsByteArray();
    } catch (IOException e) {
      throw new IOException(name + ": cannot be read", e);
    }
    try {
      // Unlike the constructor of String, this does not replace what is not UTF-8
      return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
    } catch (CharacterCodingException e) {
      throw new IOException(name + ": not in UTF-8", e);
    }
  }
}
