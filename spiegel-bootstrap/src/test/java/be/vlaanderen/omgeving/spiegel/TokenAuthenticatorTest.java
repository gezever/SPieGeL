package be.vlaanderen.omgeving.spiegel;

import static be.vlaanderen.omgeving.spiegel.StubIdentityProvider.AUDIENCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token.IdentityProvider;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token.TokenAuthenticator;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;

/** The check of tokens of feature 011, with an identity provider of the test itself. */
@ExtendWith(OutputCaptureExtension.class)
class TokenAuthenticatorTest {

  private final StubIdentityProvider provider = new StubIdentityProvider();
  private final MovingClock clock = new MovingClock();
  private TokenAuthenticator authenticator;

  @BeforeEach
  void readKeys() {
    authenticator = authenticator("roles");
    authenticator.renewKeys();
  }

  @AfterEach
  void stop() {
    provider.close();
  }

  @Test
  @DisplayName("FR-1 a caller is their issuer and subject, with the roles of the token")
  void readsCaller() {
    assertThat(authenticate(provider.token("jo", "reader", "writer")))
        .isEqualTo(new UserContext(provider.issuer() + " jo", Set.of("reader", "writer")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Bearer ", "bearer ", "BEARER   "})
  @DisplayName("FR-1 the name of the scheme can be written in any case")
  void readsSchemeInAnyCase(String scheme) {
    assertThat(authenticator.authenticate(request(scheme + provider.token("jo", "reader"))).roles())
        .containsExactly("reader");
  }

  @Test
  @DisplayName("FR-1 a caller without a token is anonymous, also with another scheme")
  void isAnonymous() {
    assertThat(authenticator.authenticate(new MockHttpServletRequest()))
        .isEqualTo(UserContext.ANONYMOUS);
    for (String other : List.of("Basic am86c2VjcmV0", "Bearers abc", "", "DPoP abc")) {
      assertThat(authenticator.authenticate(request(other))).isEqualTo(UserContext.ANONYMOUS);
    }
  }

  @Test
  @DisplayName("AC-2.1 the token of a system without a subject or roles is valid")
  void acceptsTokenOfSystem() {
    assertThat(authenticate(provider.token(claims -> claims.subject(null))))
        .isEqualTo(new UserContext("", Set.of()));
  }

  @Test
  @DisplayName("FR-1 every signature with a public key is accepted")
  void acceptsSignatures() throws Exception {
    RSAKey rsa = new RSAKeyGenerator(2048).keyID("rsa").generate();
    provider.publish(rsa);
    clock.forward(Duration.ofMinutes(5));
    authenticator.renewKeys();

    for (JWSAlgorithm algorithm : List.of(JWSAlgorithm.RS256, JWSAlgorithm.PS256)) {
      assertThat(authenticate(provider.token(rsa, algorithm, "JWT", claims -> {})).username())
          .isNotEmpty();
    }
  }

  @ParameterizedTest
  @CsvSource(
      value = {
        "JWT, true",
        "at+jwt, true",
        "application/at+jwt, true",
        "-, true",
        "logout+jwt, false"
      },
      nullValues = "-")
  @DisplayName("FR-1 the type of a token is that of an access token, or not given")
  void checksType(String type, boolean accepted) {
    String token = provider.token(provider.key, JWSAlgorithm.ES256, type, claims -> {});

    if (accepted) {
      assertThat(authenticate(token).username()).isNotEmpty();
    } else {
      assertInvalid(token);
    }
  }

  @Test
  @DisplayName("AC-2.2 a token without the right issuer, audience or expiry is refused")
  void checksClaims() {
    List<Consumer<JWTClaimsSet.Builder>> changes =
        List.of(
            claims -> claims.issuer("https://login.other.example"),
            claims -> claims.issuer(provider.issuer() + "/"),
            claims -> claims.issuer(null),
            claims -> claims.audience("other"),
            claims -> claims.audience((String) null),
            claims -> claims.expirationTime(null),
            claims -> claims.expirationTime(ago(90)),
            claims -> claims.notBeforeTime(ago(-90)));

    for (Consumer<JWTClaimsSet.Builder> change : changes) {
      assertInvalid(provider.token(change));
    }
  }

  @Test
  @DisplayName(
      "AC-2.2 clocks may differ by less than a minute, and the audience can be one of many")
  void acceptsClaims() {
    List<Consumer<JWTClaimsSet.Builder>> changes =
        List.of(
            claims -> claims.audience(List.of("other", AUDIENCE)),
            claims -> claims.expirationTime(ago(30)),
            claims -> claims.notBeforeTime(ago(-30)));

    for (Consumer<JWTClaimsSet.Builder> change : changes) {
      assertThat(authenticate(provider.token(change)).username()).isNotEmpty();
    }
  }

  @Test
  @DisplayName("AC-2.2 a token without a signature, or with one that anybody can make, is refused")
  void checksSignature() {
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(provider.issuer())
            .audience(AUDIENCE)
            .expirationTime(ago(-600))
            .build();
    byte[] known = provider.key.toPublicJWK().toJSONString().getBytes();
    JWK shared = new OctetSequenceKey.Builder(known).keyID("first").build();
    JWK sameName = StubIdentityProvider.key("first");

    assertInvalid(new PlainJWT(claims).serialize());
    assertInvalid(provider.token(shared, JWSAlgorithm.HS256, "JWT", any -> {}));
    assertInvalid(provider.token(sameName, JWSAlgorithm.ES256, "JWT", any -> {}));
    assertThat(provider.readings()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-2.2 a damaged token is refused, whatever is wrong with it, and never quoted")
  void refusesDamagedTokens() {
    String valid = provider.token("jo", "reader");
    for (String damaged : List.of("", "x", "a.b.c", "..", "{}", valid + "x", valid + ", Basic x")) {
      assertInvalid(damaged);
    }
    MockHttpServletRequest twice = request("Bearer " + valid);
    twice.addHeader("Authorization", "Bearer " + valid);
    assertThatThrownBy(() -> authenticator.authenticate(twice))
        .isInstanceOf(ProblemException.class);

    Random random = new Random(11);
    // The last character holds bits that do not count, so another one can mean the same
    for (int i = 0; i < 3000; i++) {
      StringBuilder changed = new StringBuilder(valid);
      int at = random.nextInt(valid.length() - 1);
      char other = (char) ('!' + random.nextInt(94));
      // Nor does it matter in which of the two alphabets of Base64 a signature is written
      if (sameAlphabet(other) != valid.charAt(at)) {
        changed.setCharAt(at, other);
        Throwable failure = catchThrowable(() -> authenticate(changed.toString()));
        // A change in the name of the key gives an unknown key
        assertThat(failure)
            .as(changed.toString())
            .isInstanceOfAny(ProblemException.class, RetryLaterException.class);
        assertThat(failure.getMessage()).doesNotContain(valid.substring(0, 10), "jo", "reader");
      }
    }
  }

  @Test
  @DisplayName("FR-1 roles come from a list or a text, also in a claim within a claim")
  void findsRoles() {
    Consumer<JWTClaimsSet.Builder> claims =
        builder ->
            builder
                .claim("scope", " read  write ")
                .claim("https://example.org/roles", List.of("by-url", 7, Map.of("x", "y")))
                .claim("number", 5)
                .claim("empty", "")
                .claim("a", Map.of("b.c", Map.of("d", "deep")));
    String token = provider.token(claims);

    assertThat(roles(token, "scope")).containsExactlyInAnyOrder("read", "write");
    assertThat(roles(token, "https://example.org/roles")).containsExactly("by-url");
    assertThat(roles(token, "resource_access.my.app.roles")).containsExactly("nested");
    assertThat(roles(token, "a.b.c.d", "scope")).containsExactlyInAnyOrder("deep", "read", "write");
    for (String nothing : List.of("number", "empty", "missing", "a", "a.b", "scope.x", ".", "a.")) {
      assertThat(roles(token, nothing)).as(nothing).isEmpty();
    }
  }

  @Test
  @DisplayName("AC-4.6 without an address, the keys are found in the metadata of the issuer")
  void findsKeysInMetadata() {
    TokenAuthenticator byIssuer =
        new TokenAuthenticator(
            new IdentityProvider("login", provider.issuer(), AUDIENCE, null, List.of("roles")),
            clock);
    String token = provider.token("jo", "reader");

    assertThat(byIssuer.authenticate(request("Bearer " + token)).roles()).containsExactly("reader");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"issuer\": \"https://login.other.example\", \"jwks_uri\": \"%s\"}",
        "{\"jwks_uri\": \"%s\"}",
        "{\"issuer\": \"%2$s\"}",
        "{\"issuer\": \"%2$s\", \"jwks_uri\": \"file:/etc/hosts\"}",
        "no metadata"
      })
  @DisplayName("FR-1 metadata of another issuer, or without an address of the keys, is not used")
  void checksMetadata(String metadata) {
    provider.setMetadata(metadata.formatted(provider.keys(), provider.issuer()));
    TokenAuthenticator byIssuer =
        new TokenAuthenticator(
            new IdentityProvider("login", provider.issuer(), AUDIENCE, null, List.of("roles")),
            clock);

    assertThatThrownBy(() -> byIssuer.authenticate(request("Bearer " + provider.token("jo"))))
        .isInstanceOf(RetryLaterException.class);
    assertThat(provider.readings()).isEqualTo(1);
  }

  @Test
  @DisplayName("AC-5.1, AC-5.2 without keys a token cannot be checked, until the provider is back")
  void cannotCheckWithoutKeys(CapturedOutput output) {
    provider.setDown(true);
    TokenAuthenticator started = authenticator("roles");
    started.renewKeys();
    started.renewKeys();
    String token = provider.token("jo", "reader");

    assertThat(output).containsOnlyOnce("The keys of identity provider 'login' cannot be read");
    assertThatThrownBy(() -> started.authenticate(request("Bearer " + token)))
        .isInstanceOf(RetryLaterException.class);
    assertThat(started.authenticate(new MockHttpServletRequest())).isEqualTo(UserContext.ANONYMOUS);

    provider.setDown(false);
    started.renewKeys();

    assertThat(started.authenticate(request("Bearer " + token)).roles()).containsExactly("reader");
    assertThat(output).contains("can be read again").doesNotContain(token);
  }

  @Test
  @DisplayName("AC-5.3 known keys work for a day while the provider is down, whatever others send")
  void keepsKeysWhileProviderIsDown() {
    provider.setDown(true);
    clock.forward(Duration.ofHours(23));
    String valid = lasting(provider.key);

    for (int i = 0; i < 10; i++) {
      authenticator.renewKeys();
      assertUnavailable(lasting(StubIdentityProvider.key("made-up-" + i)));
      assertThat(authenticate(valid).username()).isNotEmpty();
    }

    clock.forward(Duration.ofHours(1));
    assertUnavailable(valid);
  }

  @Test
  @DisplayName("AC-5.4 a new key of the provider works at once, for everybody who uses it")
  void acceptsNewKey() throws Exception {
    JWK added = StubIdentityProvider.key("second");
    provider.publish(added);
    provider.setDelay(Duration.ofMillis(200));
    String token = provider.token(added, JWSAlgorithm.ES256, "JWT", claims -> {});

    for (UserContext caller : atTheSameTime(20, () -> authenticate(token))) {
      assertThat(caller.username()).isNotEmpty();
    }
    assertThat(provider.readings()).isEqualTo(2);
  }

  @Test
  @DisplayName("AC-5.4 made-up keys make SPieGeL read the keys at most twice per half minute")
  void limitsReading() {
    for (int i = 0; i < 2; i++) {
      assertInvalid(signedWith("made-up-" + i));
    }
    for (int i = 0; i < 10; i++) {
      assertUnavailable(signedWith("more-" + i));
    }
    assertThat(provider.readings()).isEqualTo(3);

    clock.forward(Duration.ofSeconds(30));
    assertInvalid(signedWith("later"));
    assertThat(provider.readings()).isEqualTo(4);
  }

  @Test
  @DisplayName("AC-2.2 the token of another provider, or an old one, never counts as a new key")
  void doesNotReadKeysForWhatCannotBeValid() {
    JWK other = StubIdentityProvider.key("other");
    for (int i = 0; i < 5; i++) {
      assertInvalid(
          provider.token(other, JWSAlgorithm.ES256, "JWT", c -> c.issuer("https://x.example")));
      assertInvalid(
          provider.token(other, JWSAlgorithm.ES256, "JWT", c -> c.expirationTime(ago(90))));
    }
    assertThat(provider.readings()).isEqualTo(1);
  }

  @Test
  @DisplayName("NFR-PERF-01 nobody waits for a slow provider while the keys are renewed")
  void renewsInBackground() throws Exception {
    clock.forward(Duration.ofMinutes(5));
    provider.setDelay(Duration.ofSeconds(1));
    String token = provider.token("jo", "reader");

    try (var background = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<?> renewal = background.submit(authenticator::renewKeys);
      while (provider.readings() < 2) {
        Thread.sleep(5);
      }
      atTheSameTime(20, () -> authenticate(token));
      assertThat(renewal.isDone()).isFalse();
    }
    assertThat(provider.readings()).isEqualTo(2);
    authenticator.renewKeys();
    assertThat(provider.readings()).as("they are new enough").isEqualTo(2);
  }

  @Test
  @DisplayName("AC-5.2 a provider that is too slow counts as one that is down")
  void doesNotWaitLong() {
    provider.setDelay(Duration.ofSeconds(10));
    long start = System.nanoTime();

    assertUnavailable(signedWith("unknown"));

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
  }

  @Test
  @DisplayName("AC-5.1, AC-5.3 a provider that answers one byte at a time does not hold up anybody")
  void doesNotWaitForTricklingAnswer() {
    String valid = lasting(provider.key);
    provider.setTrickling(true);
    clock.forward(Duration.ofMinutes(5));
    long start = System.nanoTime();

    authenticator.renewKeys();

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(6));
    assertThat(authenticate(valid).username()).isNotEmpty();

    provider.setTrickling(false);
    authenticator.renewKeys();
    assertThat(provider.readings()).as("it is not stuck").isEqualTo(3);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"keys\": []}",
        "{\"keys\": [{\"kty\": \"oct\", \"kid\": \"first\", \"k\": \"AAAA\"}]}",
        "{\"keys\": [{\"kty\": \"new\", \"kid\": \"first\"}]}",
        "{\"keys\": [%s]}"
      })
  @DisplayName(
      "AC-5.3 an answer without a key that can check a signature does not replace the keys")
  void keepsKeysWhenProviderGivesNone(String keySet, CapturedOutput output) {
    String valid = lasting(provider.key);
    String forEncryption =
        provider.key.toPublicJWK().toJSONString().replaceFirst("\\{", "{\"use\": \"enc\", ");
    provider.setKeySet(keySet.formatted(forEncryption));
    clock.forward(Duration.ofMinutes(5));

    authenticator.renewKeys();

    assertThat(authenticate(valid).username()).isNotEmpty();
    assertThat(output).containsOnlyOnce("The keys of identity provider 'login' cannot be read");

    // It is tried again at the next turn, and not after five minutes
    provider.setKeySet(null);
    authenticator.renewKeys();
    assertThat(output).contains("can be read again");
  }

  @Test
  @DisplayName("FR-1 only a scope is a list in one text; any other text is the name of one role")
  void doesNotSplitNames() {
    String token =
        provider.token(
            builder ->
                builder
                    .claim("role", " Guest Reader ")
                    .claim("a", Map.of("scope", "read write", "role", "Guest Reader"))
                    .claim("scp", "read write"));

    assertThat(roles(token, "role")).containsExactly("Guest Reader");
    assertThat(roles(token, "a.role")).containsExactly("Guest Reader");
    assertThat(roles(token, "a.scope")).containsExactlyInAnyOrder("read", "write");
    assertThat(roles(token, "scp")).containsExactlyInAnyOrder("read", "write");
  }

  private static char sameAlphabet(char character) {
    return switch (character) {
      case '+' -> '-';
      case '/' -> '_';
      default -> character;
    };
  }

  private TokenAuthenticator authenticator(String... roleClaims) {
    return new TokenAuthenticator(
        new IdentityProvider(
            "login", provider.issuer(), AUDIENCE, provider.keys(), List.of(roleClaims)),
        clock);
  }

  private Set<String> roles(String token, String... claims) {
    return authenticator(claims).authenticate(request("Bearer " + token)).roles();
  }

  private UserContext authenticate(String token) {
    return authenticator.authenticate(request("Bearer " + token));
  }

  private String signedWith(String key) {
    return provider.token(StubIdentityProvider.key(key), JWSAlgorithm.ES256, "JWT", claims -> {});
  }

  private String lasting(JWK key) {
    return provider.token(
        key, JWSAlgorithm.ES256, "JWT", claims -> claims.expirationTime(ago(-3 * 86_400)));
  }

  private void assertInvalid(String token) {
    assertThatThrownBy(() -> authenticate(token))
        .as(token)
        .isInstanceOfSatisfying(
            ProblemException.class, e -> assertThat(e.type()).isEqualTo(ProblemType.INVALID_TOKEN));
  }

  private void assertUnavailable(String token) {
    assertThatThrownBy(() -> authenticate(token)).isInstanceOf(RetryLaterException.class);
  }

  private static MockHttpServletRequest request(String authorization) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Authorization", authorization);
    return request;
  }

  private static Date ago(long seconds) {
    return Date.from(Instant.now().minusSeconds(seconds));
  }

  private static <T> List<T> atTheSameTime(int times, Callable<T> task) throws Exception {
    List<T> results = new ArrayList<>();
    try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<T>> running = new ArrayList<>();
      for (int i = 0; i < times; i++) {
        running.add(callers.submit(task));
      }
      for (Future<T> one : running) {
        results.add(one.get());
      }
    }
    return results;
  }

  private static final class MovingClock extends Clock {

    private volatile Duration ahead = Duration.ZERO;

    void forward(Duration duration) {
      ahead = ahead.plus(duration);
    }

    @Override
    public Instant instant() {
      return Instant.now().plus(ahead);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
