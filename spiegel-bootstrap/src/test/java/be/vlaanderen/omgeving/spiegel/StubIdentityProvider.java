package be.vlaanderen.omgeving.spiegel;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** An identity provider that gives the tokens that a test needs, and that can be down or slow. */
final class StubIdentityProvider implements AutoCloseable {

  static final String AUDIENCE = "example";

  /** The key that signs the tokens, unless a test says otherwise. */
  final ECKey key = key("first");

  private final List<JWK> published = new CopyOnWriteArrayList<>(List.of(key));
  private final AtomicInteger readings = new AtomicInteger();
  private final HttpServer server;
  private volatile boolean down;
  private volatile Duration delay = Duration.ZERO;
  private volatile boolean trickling;
  private volatile String keySet;
  private volatile String metadata;

  StubIdentityProvider() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    metadata =
        "{\"issuer\": \"%s\", \"jwks_uri\": \"%s\"}".formatted(issuer(), address("/internal"));
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/.well-known/openid-configuration", http -> answer(http, metadata));
    server.createContext(
        "/internal",
        http -> {
          readings.incrementAndGet();
          answer(http, keySet == null ? new JWKSet(published).toString(true) : keySet);
        });
    server.start();
  }

  static ECKey key(String id) {
    try {
      return new ECKeyGenerator(Curve.P_256).keyID(id).generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private void answer(HttpExchange http, String body) throws IOException {
    try (http) {
      Thread.sleep(delay);
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      http.sendResponseHeaders(down ? 503 : 200, bytes.length);
      for (byte one : trickling ? bytes : new byte[0]) {
        http.getResponseBody().write(one);
        http.getResponseBody().flush();
        Thread.sleep(200);
      }
      if (!trickling) {
        http.getResponseBody().write(bytes);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private URI address(String path) {
    return URI.create("http://localhost:" + server.getAddress().getPort() + path);
  }

  String issuer() {
    return address("").toString();
  }

  /** The address of the keys. */
  URI keys() {
    return address("/internal");
  }

  /** How often the keys were asked for, also if they were not given. */
  int readings() {
    return readings.get();
  }

  void publish(JWK added) {
    published.add(added);
  }

  void setDown(boolean down) {
    this.down = down;
  }

  void setDelay(Duration delay) {
    this.delay = delay;
  }

  /** Whether the answer comes one byte at a time, so that no wait for data is ever long. */
  void setTrickling(boolean trickling) {
    this.trickling = trickling;
  }

  /** Gives this text instead of the keys; {@code null} for the keys again. */
  void setKeySet(String keySet) {
    this.keySet = keySet;
  }

  void setMetadata(String metadata) {
    this.metadata = metadata;
  }

  /** A valid token for somebody with these roles. */
  String token(String subject, String... roles) {
    return token(claims -> claims.subject(subject).claim("roles", List.of(roles)));
  }

  /** A token that differs from a valid one in its claims. */
  String token(Consumer<JWTClaimsSet.Builder> change) {
    return token(key, JWSAlgorithm.ES256, "JWT", change);
  }

  String token(
      JWK signer, JWSAlgorithm algorithm, String type, Consumer<JWTClaimsSet.Builder> change) {
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer())
            .subject("somebody")
            .audience(AUDIENCE)
            .claim("resource_access", Map.of("my.app", Map.of("roles", List.of("nested"))))
            .expirationTime(Date.from(Instant.now().plusSeconds(600)));
    change.accept(claims);
    SignedJWT token =
        new SignedJWT(
            new JWSHeader.Builder(algorithm)
                .keyID(signer.getKeyID())
                .type(type == null ? null : new JOSEObjectType(type))
                .build(),
            claims.build());
    try {
      token.sign(signer(signer));
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
    return token.serialize();
  }

  private static JWSSigner signer(JWK key) throws JOSEException {
    return switch (key) {
      case RSAKey rsa -> new RSASSASigner(rsa);
      case ECKey ec -> new ECDSASigner(ec);
      case OctetSequenceKey shared -> new MACSigner(shared);
      default -> throw new IllegalArgumentException(key.getKeyType().getValue());
    };
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
