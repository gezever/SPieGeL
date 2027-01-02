package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token;

import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyType;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jose.util.JSONObjectUtils;
import java.io.IOException;
import java.net.URI;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;

/**
 * The public keys of an identity provider. They are renewed in the background, so that requests do
 * not wait for it. Only an unknown key makes a request read them, because it can be a new one.
 *
 * <p>The sources of Nimbus do not fit: they hold back the keys that they know as well, once made-up
 * tokens have used up the limit on reading while the provider is down.
 */
@Slf4j
final class ProviderKeys implements JWKSource<SecurityContext> {

  private static final Duration RENEWED_AFTER = Duration.ofMinutes(5);

  /** How long keys go on working while the provider is down. */
  private static final Duration KEPT_FOR = Duration.ofDays(1);

  /** Requests may make SPieGeL read the keys twice in this time. */
  static final Duration LIMITED_PER = Duration.ofSeconds(30);

  private static final int TIMEOUT_MS = 2000;

  /** For a whole reading. The time-out above is for each wait, and there can be many of them. */
  private static final Duration DEADLINE = Duration.ofSeconds(4);

  private static final int MAX_BYTES = 256 * 1024;

  private record Known(JWKSet keys, Instant readAt) {}

  private final IdentityProvider provider;
  private final Clock clock;
  private final DefaultResourceRetriever http =
      new DefaultResourceRetriever(TIMEOUT_MS, TIMEOUT_MS, MAX_BYTES);
  private final ReentrantLock reading = new ReentrantLock();
  private volatile Known known;

  // Guarded by the lock
  private Instant lastForRequest = Instant.MIN;
  private Instant lastButOneForRequest = Instant.MIN;
  private boolean failing;

  ProviderKeys(IdentityProvider provider, Clock clock) {
    this.provider = provider;
    this.clock = clock;
  }

  /**
   * Returns the keys that can have signed a token; none if the provider does not have that key.
   *
   * @throws KeySourceException if that cannot be known now
   */
  @Override
  public List<JWK> get(JWKSelector selector, SecurityContext context) throws KeySourceException {
    Known before = usable();
    if (before != null) {
      List<JWK> found = selector.select(before.keys());
      if (!found.isEmpty()) {
        return found;
      }
    }
    return selector.select(readForRequest(before).keys());
  }

  /** Reads the keys if they are missing or getting old. A failure only gives a warning. */
  void renew() {
    Known current = known;
    if (current != null && clock.instant().isBefore(current.readAt().plus(RENEWED_AFTER))) {
      return;
    }
    reading.lock();
    try {
      read();
    } catch (KeySourceException e) {
      // It is in the log
    } finally {
      reading.unlock();
    }
  }

  private Known usable() {
    Known current = known;
    return current != null && clock.instant().isBefore(current.readAt().plus(KEPT_FOR))
        ? current
        : null;
  }

  private Known readForRequest(Known before) throws KeySourceException {
    try {
      if (!reading.tryLock(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
        throw new KeySourceException("The identity provider takes too long to give its keys");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new KeySourceException("The request was ended while it waited for the keys", e);
    }
    try {
      Known current = usable();
      if (current != null && current != before) {
        return current; // another request has just read them
      }
      Instant now = clock.instant();
      if (now.isBefore(lastButOneForRequest.plus(LIMITED_PER))) {
        throw new KeySourceException("The key is not known, and the keys were read just now");
      }
      lastButOneForRequest = lastForRequest;
      lastForRequest = now;
      return read();
    } finally {
      reading.unlock();
    }
  }

  private Known read() throws KeySourceException {
    try {
      JWKSet keys = inTime(() -> JWKSet.parse(get(address())));
      if (keys.getKeys().stream().noneMatch(ProviderKeys::canCheckSignature)) {
        // It would put every caller with a token out, so it is a fault and not a new set
        throw new IOException("Its answer has no key that can check a signature");
      }
      known = new Known(keys, clock.instant());
    } catch (IOException | RuntimeException e) {
      if (!failing) {
        failing = true;
        log.atWarn()
            .addKeyValue("spiegel.identity_provider", provider.name())
            .log(
                "The keys of identity provider '{}' cannot be read. {} {}",
                provider.name(),
                usable() == null
                    ? "Until they can, callers with a token get an error."
                    : "Until they can, the keys that are known go on working, for a day at most.",
                e.getMessage());
      }
      throw new KeySourceException("The keys of the identity provider cannot be read", e);
    }
    if (failing) {
      failing = false;
      log.atInfo()
          .addKeyValue("spiegel.identity_provider", provider.name())
          .log("The keys of identity provider '{}' can be read again", provider.name());
    }
    return known;
  }

  private static boolean canCheckSignature(JWK key) {
    return (KeyType.RSA.equals(key.getKeyType()) || KeyType.EC.equals(key.getKeyType()))
        && !KeyUse.ENCRYPTION.equals(key.getKeyUse());
  }

  private static JWKSet inTime(Callable<JWKSet> reading) throws IOException {
    FutureTask<JWKSet> answer = new FutureTask<>(reading);
    Thread.ofVirtual().name("identity-provider-keys").start(answer);
    try {
      return answer.get(DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      throw new IOException("It takes too long to answer", e);
    } catch (ExecutionException e) {
      throw new IOException(e.getCause().getMessage(), e.getCause());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("SPieGeL stopped waiting for it", e);
    } finally {
      // Interrupts a virtual thread that still waits for data, which closes the connection
      answer.cancel(true);
    }
  }

  private URI address() throws IOException, ParseException {
    if (provider.keys() != null) {
      return provider.keys();
    }
    String issuer = provider.issuer();
    Map<String, Object> metadata =
        JSONObjectUtils.parse(
            get(
                URI.create(
                    issuer
                        + (issuer.endsWith("/") ? "" : "/")
                        + ".well-known/openid-configuration")));
    if (!issuer.equals(metadata.get("issuer"))) {
      throw new IOException("Its metadata is that of another issuer: " + metadata.get("issuer"));
    }
    URI keys = JSONObjectUtils.getURI(metadata, "jwks_uri");
    if (keys == null || !List.of("http", "https").contains(String.valueOf(keys.getScheme()))) {
      throw new IOException("Its metadata has no address of the keys");
    }
    return keys;
  }

  private String get(URI address) throws IOException {
    return http.retrieveResource(address.toURL()).getContent();
  }
}
