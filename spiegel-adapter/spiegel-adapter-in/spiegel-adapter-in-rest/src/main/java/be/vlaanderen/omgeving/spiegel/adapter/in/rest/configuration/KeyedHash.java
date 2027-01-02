package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Makes the hash that stands for a query or a caller in the log, so that a slow query or a caller
 * that comes back can be recognised, without the text or the name (ADR 0018). Without the key,
 * nobody can try whether a hash is that of something that they guess.
 */
public final class KeyedHash {

  private static final String ALGORITHM = "HmacSHA256";
  private static final int KEY_LENGTH = 32;

  private final SecretKeySpec key;

  private KeyedHash(byte[] key) {
    this.key = new SecretKeySpec(key, ALGORITHM);
  }

  /**
   * @param secret the key, or {@code null} or blank to make one. The hashes can then only be
   *     compared within this node, until it stops
   */
  public static KeyedHash of(String secret) {
    if (secret != null && !secret.isBlank()) {
      return new KeyedHash(secret.getBytes(StandardCharsets.UTF_8));
    }
    byte[] key = new byte[KEY_LENGTH];
    new SecureRandom().nextBytes(key);
    return new KeyedHash(key);
  }

  /** The hash of a text, in hexadecimal digits. */
  public String hash(String text) {
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(key);
      return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Every Java platform has " + ALGORITHM, e);
    }
  }
}
