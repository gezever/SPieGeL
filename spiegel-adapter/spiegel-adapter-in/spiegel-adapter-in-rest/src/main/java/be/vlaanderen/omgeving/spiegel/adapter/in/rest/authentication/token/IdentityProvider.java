package be.vlaanderen.omgeving.spiegel.adapter.in.rest.authentication.token;

import java.net.URI;
import java.util.List;

/**
 * An identity provider whose tokens are accepted.
 *
 * @param name its name in the configuration
 * @param issuer what a token must have as its issuer
 * @param audience what a token must have among its audiences
 * @param keys the address of the public keys, or {@code null} to find it in the metadata of the
 *     issuer
 * @param roleClaims the claims that hold the roles. A dot leads to a claim within a claim
 */
public record IdentityProvider(
    String name, String issuer, String audience, URI keys, List<String> roleClaims) {

  public IdentityProvider {
    roleClaims = List.copyOf(roleClaims);
  }
}
