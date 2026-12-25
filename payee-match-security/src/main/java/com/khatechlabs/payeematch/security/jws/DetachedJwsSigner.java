package com.khatechlabs.payeematch.security.jws;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.util.Base64URL;
import java.security.PrivateKey;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Signs a message body as a detached JWS with an unencoded payload (RFC 7515 appendix F and RFC
 * 7797: {@code b64=false}), the form used for HTTP message signatures in open banking schemes.
 *
 * <p>The result has the form {@code header..signature}; the body travels unchanged in the HTTP
 * request and the signature goes in a header such as {@code x-jws-signature}.
 *
 * <pre>{@code
 * DetachedJwsSigner signer = DetachedJwsSigner.builder(signingKey, JwsAlgorithm.PS256, "kid-1")
 *     .issuedAtHeader("http://openbanking.org.uk/iat")
 *     .criticalHeader("http://openbanking.org.uk/iss", "0015800001041RHAAY/abc")
 *     .build();
 * String signature = signer.sign(body);
 * }</pre>
 *
 * <p>Header names and values a scheme requires are configurable, because they come from the
 * scheme's own specification. Every custom header is listed in {@code crit}.
 *
 * <p>Each signature also carries a random {@code jti} header, so two identical messages signed in
 * the same second still have different signatures and a replay check on the receiving side does not
 * reject the second one. It is not listed in {@code crit}, so receivers that do not know it ignore
 * it (RFC 7515 section 4). Turn it off with {@link Builder#uniqueIdHeader} if a scheme forbids
 * extra headers. Instances are immutable and thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class DetachedJwsSigner {

  private final JWSSigner signer;
  private final JwsAlgorithm algorithm;
  private final String kid;
  private final String issuedAtHeader;
  private final String uniqueIdHeader;
  private final Map<String, Object> headers;
  private final String type;
  private final Clock clock;

  private DetachedJwsSigner(Builder b) throws JOSEException {
    this.algorithm = b.algorithm;
    this.signer =
        b.algorithm == JwsAlgorithm.ES256
            ? new ECDSASigner(b.key, Curve.P_256)
            : new RSASSASigner(b.key);
    this.kid = b.kid;
    this.issuedAtHeader = b.issuedAtHeader;
    this.uniqueIdHeader = b.uniqueIdHeader;
    this.headers = Map.copyOf(b.headers);
    this.type = b.type;
    this.clock = b.clock;
  }

  /** Starts a builder for a key, its algorithm and its identifier. */
  public static Builder builder(PrivateKey key, JwsAlgorithm algorithm, String kid) {
    return new Builder(key, algorithm, kid);
  }

  /** Signs {@code payload} and returns {@code header..signature}. */
  public String sign(byte[] payload) {
    Set<String> crit = new LinkedHashSet<>();
    crit.add("b64");
    JWSHeader.Builder h =
        new JWSHeader.Builder(algorithm.nimbus()).keyID(kid).base64URLEncodePayload(false);
    if (type != null) {
      h.type(new JOSEObjectType(type));
    }
    if (issuedAtHeader != null) {
      h.customParam(issuedAtHeader, clock.instant().getEpochSecond());
      crit.add(issuedAtHeader);
    }
    if (uniqueIdHeader != null) {
      h.customParam(uniqueIdHeader, UUID.randomUUID().toString());
    }
    for (Map.Entry<String, Object> e : headers.entrySet()) {
      h.customParam(e.getKey(), e.getValue());
      crit.add(e.getKey());
    }
    JWSHeader header = h.criticalParams(crit).build();
    String encodedHeader = header.toBase64URL().toString();
    byte[] signingInput = DetachedJws.signingInput(encodedHeader, payload);
    try {
      Base64URL signature = signer.sign(header, signingInput);
      return encodedHeader + ".." + signature;
    } catch (JOSEException e) {
      throw new IllegalStateException("Signing failed", e);
    }
  }

  /** Builder for {@link DetachedJwsSigner}. */
  public static final class Builder {
    private final PrivateKey key;
    private final JwsAlgorithm algorithm;
    private final String kid;
    private final Map<String, Object> headers = new LinkedHashMap<>();
    private String issuedAtHeader = "iat";
    private String uniqueIdHeader = "jti";
    private String type;
    private Clock clock = Clock.systemUTC();

    private Builder(PrivateKey key, JwsAlgorithm algorithm, String kid) {
      if (key == null || algorithm == null || kid == null || kid.isBlank()) {
        throw new IllegalArgumentException("key, algorithm and kid are required");
      }
      this.key = key;
      this.algorithm = algorithm;
      this.kid = kid;
    }

    /**
     * Name of the header carrying the signing time in seconds, listed in {@code crit}; default
     * {@code iat}. Null leaves it out.
     */
    public Builder issuedAtHeader(String name) {
      this.issuedAtHeader = name;
      return this;
    }

    /**
     * Name of the header carrying a random id that makes every signature unique; default {@code
     * jti}. It is not listed in {@code crit}. Null leaves it out.
     */
    public Builder uniqueIdHeader(String name) {
      if (name != null && DetachedJws.RESERVED.contains(name)) {
        throw new IllegalArgumentException(name + " is set by the signer");
      }
      this.uniqueIdHeader = name;
      return this;
    }

    /** Adds a fixed header that the receiver must understand; it is listed in {@code crit}. */
    public Builder criticalHeader(String name, Object value) {
      if (DetachedJws.RESERVED.contains(name)) {
        throw new IllegalArgumentException(name + " is set by the signer");
      }
      headers.put(name, value);
      return this;
    }

    /** Sets the {@code typ} header, for example {@code JOSE}. Not set by default. */
    public Builder type(String value) {
      this.type = value;
      return this;
    }

    /** Clock for the signing time; for tests. */
    public Builder clock(Clock value) {
      this.clock = value;
      return this;
    }

    /**
     * Builds the signer.
     *
     * @throws IllegalArgumentException if the key does not suit the algorithm
     */
    public DetachedJwsSigner build() {
      try {
        return new DetachedJwsSigner(this);
      } catch (JOSEException | IllegalArgumentException e) {
        throw new IllegalArgumentException("Key does not suit " + algorithm, e);
      }
    }
  }
}
