package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Makes the hash that stands for a query in the log, so that a recurring slow query can be
 * recognised without its text (ADR 0018). Without the key, nobody can try whether a hash is that of
 * a query that they guess.
 */
public final class QueryHash {

  private static final String ALGORITHM = "HmacSHA256";
  private static final int KEY_LENGTH = 32;

  private final SecretKeySpec key;

  private QueryHash(byte[] key) {
    this.key = new SecretKeySpec(key, ALGORITHM);
  }

  /**
   * @param secret the key, or {@code null} or blank to make one. The hashes can then only be
   *     compared within this node, until it stops
   */
  public static QueryHash of(String secret) {
    if (secret != null && !secret.isBlank()) {
      return new QueryHash(secret.getBytes(StandardCharsets.UTF_8));
    }
    byte[] key = new byte[KEY_LENGTH];
    new SecureRandom().nextBytes(key);
    return new QueryHash(key);
  }

  /** The hash of the text of a query, in hexadecimal digits. */
  public String hash(String query) {
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(key);
      return HexFormat.of().formatHex(mac.doFinal(query.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Every Java platform has " + ALGORITHM, e);
    }
  }
}
