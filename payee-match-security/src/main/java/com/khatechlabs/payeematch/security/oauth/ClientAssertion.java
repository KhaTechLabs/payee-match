package com.khatechlabs.payeematch.security.oauth;

import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Creates the signed JWT a client presents instead of a secret ({@code private_key_jwt}, RFC 7523):
 * issuer and subject are the client id, the audience is the authorisation server, and each
 * assertion has a fresh {@code jti} and a short lifetime.
 *
 * @author Navjyot Joshi
 */
public final class ClientAssertion {

  private final JWSSigner signer;
  private final JWSAlgorithm algorithm;
  private final String kid;
  private final String clientId;
  private final String audience;
  private final Duration lifetime;
  private final Clock clock;

  /**
   * Creates the factory.
   *
   * @param lifetime how long each assertion is valid; keep it short, for example one minute
   */
  public ClientAssertion(
      PrivateKey key,
      JwsAlgorithm algorithm,
      String kid,
      String clientId,
      String audience,
      Duration lifetime,
      Clock clock) {
    if (key == null || algorithm == null || kid == null || clientId == null || audience == null) {
      throw new IllegalArgumentException("key, algorithm, kid, clientId and audience are required");
    }
    try {
      this.signer =
          algorithm == JwsAlgorithm.ES256
              ? new ECDSASigner(key, Curve.P_256)
              : new RSASSASigner(key);
    } catch (JOSEException | IllegalArgumentException e) {
      throw new IllegalArgumentException("Key does not suit " + algorithm, e);
    }
    this.algorithm = algorithm == JwsAlgorithm.ES256 ? JWSAlgorithm.ES256 : JWSAlgorithm.PS256;
    this.kid = kid;
    this.clientId = clientId;
    this.audience = audience;
    this.lifetime = lifetime;
    this.clock = clock;
  }

  /** A new signed assertion. */
  public String create() {
    Instant now = clock.instant();
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(clientId)
            .subject(clientId)
            .audience(audience)
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plus(lifetime)))
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(algorithm).keyID(kid).build(), claims);
    try {
      jwt.sign(signer);
    } catch (JOSEException e) {
      throw new TokenException("Client assertion could not be signed", e);
    }
    return jwt.serialize();
  }
}
