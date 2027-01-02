package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.Authenticator;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.RetryLaterException;
import be.vlaanderen.omgeving.spiegel.model.UserContext;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import jakarta.servlet.http.HttpServletRequest;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Callers prove who they are with a signed token of an identity provider, in {@code Authorization:
 * Bearer}. SPieGeL checks it without asking that provider, but for its public keys.
 */
public final class TokenAuthenticator implements Authenticator {

  private static final String SCHEME = "Bearer";

  /** What a client is told with {@code 401} (RFC 6750). */
  private static final String CHALLENGE = "Bearer error=\"invalid_token\"";

  /** How much the clocks of the provider and of SPieGeL may differ. */
  private static final Duration CLOCK_SKEW = Duration.ofMinutes(1);

  private final IdentityProvider provider;
  private final Clock clock;
  private final RoleClaims roles;
  private final ProviderKeys keys;
  private final JwtDecoder decoder;

  public TokenAuthenticator(IdentityProvider provider, Clock clock) {
    this.provider = provider;
    this.clock = clock;
    this.roles = new RoleClaims(provider.roleClaims());
    this.keys = new ProviderKeys(provider, clock);
    this.decoder = decoder(provider, keys, clock);
  }

  private static JwtDecoder decoder(IdentityProvider provider, ProviderKeys keys, Clock clock) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSource(keys)
            // Only these, which all have a public key
            .jwsAlgorithms(accepted -> accepted.addAll(List.of(SignatureAlgorithm.values())))
            .jwtProcessorCustomizer(
                processor ->
                    processor.setJWSTypeVerifier(
                        new DefaultJOSEObjectTypeVerifier<>(
                            null,
                            JOSEObjectType.JWT,
                            // The type of access tokens, which can be written in two ways (RFC
                            // 9068)
                            new JOSEObjectType("at+jwt"),
                            new JOSEObjectType("application/at+jwt"))))
            .build();
    JwtTimestampValidator time = new JwtTimestampValidator(CLOCK_SKEW);
    time.setAllowEmptyExpiryClaim(false);
    time.setClock(clock);
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            time,
            new JwtIssuerValidator(provider.issuer()),
            new JwtAudienceValidator(provider.audience())));
    return decoder;
  }

  /** Reads the keys of the provider if they are missing or getting old, to be called regularly. */
  public void renewKeys() {
    keys.renew();
  }

  @Override
  public UserContext authenticate(HttpServletRequest request) {
    List<String> sent = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
    if (sent.stream().noneMatch(TokenAuthenticator::isToken)) {
      return UserContext.ANONYMOUS;
    }
    if (sent.size() > 1) {
      throw invalid("There is more than one Authorization header.");
    }
    Jwt token = check(sent.getFirst().substring(SCHEME.length()).strip());
    return new UserContext(username(token), roles.read(token.getClaims()));
  }

  private static boolean isToken(String header) {
    return header.regionMatches(true, 0, SCHEME, 0, SCHEME.length())
        && (header.length() == SCHEME.length()
            || Character.isWhitespace(header.charAt(SCHEME.length())));
  }

  /** The issuer is part of it, because another one can give the same name to somebody else. */
  private static String username(Jwt token) {
    String subject = token.getSubject();
    return subject == null || subject.isBlank()
        ? ""
        : token.getClaimAsString("iss") + " " + subject;
  }

  private Jwt check(String token) {
    refuseWithoutKey(token);
    try {
      return decoder.decode(token);
    } catch (JwtValidationException e) {
      throw invalid(
          e.getErrors().stream().map(OAuth2Error::getDescription).collect(Collectors.joining(" ")));
    } catch (JwtException e) {
      for (Throwable cause = e; cause != null; cause = cause.getCause()) {
        if (cause instanceof KeySourceException) {
          throw new RetryLaterException(
              ProblemType.IDENTITY_PROVIDER_UNAVAILABLE,
              cause.getMessage(),
              ProviderKeys.LIMITED_PER);
        }
      }
      // The messages of these exceptions can quote the token
      throw invalid("Its type or signature is not accepted.");
    }
  }

  /**
   * Refuses what no key can make valid. A client that goes on sending the token of another
   * environment, or an old one, then always hears so, and never makes SPieGeL read the keys.
   */
  private void refuseWithoutKey(String token) {
    JWTClaimsSet claims;
    try {
      claims = JWTParser.parse(token).getJWTClaimsSet();
    } catch (ParseException | RuntimeException e) {
      claims = null;
    }
    if (claims == null) {
      throw invalid("It is not a JSON Web Token.");
    }
    if (!provider.issuer().equals(claims.getIssuer())) {
      throw invalid("It has another issuer.");
    }
    if (claims.getExpirationTime() == null) {
      throw invalid("It has no time at which it expires.");
    }
    if (claims.getExpirationTime().toInstant().plus(CLOCK_SKEW).isBefore(clock.instant())) {
      throw invalid("It has expired.");
    }
  }

  /**
   * @param reason what is wrong with the token, without quoting it
   */
  private static ProblemException invalid(String reason) {
    return new ProblemException(ProblemType.INVALID_TOKEN, "The token is not valid. " + reason)
        .challenging(CHALLENGE);
  }
}
