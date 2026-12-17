package com.khatechlabs.payeematch.security.jws;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.util.Base64URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Verifies a detached JWS with an unencoded payload against the message body it signs.
 *
 * <p>Checks, in order: the length ({@link #MAX_SIGNATURE_LENGTH}); the form {@code
 * header..signature}; an allowed algorithm; {@code b64=false} listed in {@code crit}; no critical
 * header the verifier does not know; the required headers; a known {@code kid}; the signature; the
 * signing time; and that the signature was not seen before. Any failure throws {@link
 * JwsVerificationException}.
 *
 * <pre>{@code
 * DetachedJwsVerifier verifier = DetachedJwsVerifier.builder(directory::publicKey)
 *     .issuedAtHeader("http://openbanking.org.uk/iat")
 *     .requiredHeaders("http://openbanking.org.uk/iss")
 *     .replayCache(new InMemoryReplayCache(100_000, Clock.systemUTC()))
 *     .build();
 * VerifiedSignature v = verifier.verify(signatureHeader, body);
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class DetachedJwsVerifier {

  /**
   * Longest signature accepted, in characters. A detached JWS with a few headers is well under 2
   * KB; this bounds the work an untrusted header can cause before any check.
   */
  public static final int MAX_SIGNATURE_LENGTH = 8 * 1024;

  /** Smallest RSA key accepted for PS256, in bits (NIST SP 800-131A). */
  public static final int MIN_RSA_KEY_BITS = 2048;

  /** A signature that passed every check, with its headers for further checks by the caller. */
  public record VerifiedSignature(
      String kid, JwsAlgorithm algorithm, Optional<Instant> issuedAt, Map<String, Object> headers) {

    /** Copies the headers. */
    public VerifiedSignature {
      headers = Map.copyOf(headers);
    }
  }

  private final PublicKeyResolver keys;
  private final Set<JwsAlgorithm> algorithms;
  private final String issuedAtHeader;
  private final Set<String> requiredHeaders;
  private final Set<String> knownCritical;
  private final Duration maxAge;
  private final Duration clockSkew;
  private final ReplayCache replayCache;
  private final Clock clock;

  private DetachedJwsVerifier(Builder b) {
    this.keys = b.keys;
    this.algorithms = Set.copyOf(b.algorithms);
    this.issuedAtHeader = b.issuedAtHeader;
    this.requiredHeaders = Set.copyOf(b.requiredHeaders);
    Set<String> known = new HashSet<>(b.requiredHeaders);
    known.addAll(b.optionalCritical);
    known.add("b64");
    if (b.issuedAtHeader != null) {
      known.add(b.issuedAtHeader);
    }
    this.knownCritical = Set.copyOf(known);
    this.maxAge = b.maxAge;
    this.clockSkew = b.clockSkew;
    this.replayCache = b.replayCache;
    this.clock = b.clock;
  }

  /** Starts a builder that looks up keys with {@code keys}. */
  public static Builder builder(PublicKeyResolver keys) {
    return new Builder(keys);
  }

  /** Verifies {@code jws} against {@code payload}. */
  public VerifiedSignature verify(String jws, byte[] payload) throws JwsVerificationException {
    if (jws == null || payload == null) {
      throw new JwsVerificationException("Signature is missing");
    }
    if (jws.length() > MAX_SIGNATURE_LENGTH) {
      throw new JwsVerificationException("Signature is too long");
    }
    int first = jws.indexOf('.');
    int last = jws.lastIndexOf('.');
    if (first <= 0 || last != first + 1 || last == jws.length() - 1) {
      throw new JwsVerificationException("Signature is not a detached JWS (header..signature)");
    }
    String encodedHeader = jws.substring(0, first);
    Base64URL signature = new Base64URL(jws.substring(last + 1));

    JWSHeader header;
    try {
      header = JWSHeader.parse(new Base64URL(encodedHeader));
    } catch (ParseException e) {
      throw new JwsVerificationException("Signature header is malformed", e);
    }
    JwsAlgorithm algorithm = JwsAlgorithm.of(header.getAlgorithm());
    if (algorithm == null || !algorithms.contains(algorithm)) {
      throw new JwsVerificationException("Signature algorithm is not allowed");
    }
    Set<String> crit = header.getCriticalParams() == null ? Set.of() : header.getCriticalParams();
    if (header.isBase64URLEncodePayload() || !crit.contains("b64")) {
      throw new JwsVerificationException("Signature must use an unencoded payload (b64=false)");
    }
    for (String name : crit) {
      if (!knownCritical.contains(name)) {
        throw new JwsVerificationException("Signature has an unsupported critical header");
      }
      if (!"b64".equals(name) && header.getCustomParam(name) == null) {
        throw new JwsVerificationException("Signature lists a critical header it does not carry");
      }
    }
    for (String name : requiredHeaders) {
      if (!crit.contains(name) || header.getCustomParam(name) == null) {
        throw new JwsVerificationException("Signature lacks required header " + name);
      }
    }
    Optional<Instant> issuedAt = issuedAt(header, crit);

    String kid = header.getKeyID();
    if (kid == null || kid.isBlank()) {
      throw new JwsVerificationException("Signature has no key identifier");
    }
    PublicKey key =
        keys.resolve(kid).orElseThrow(() -> new JwsVerificationException("Signing key is unknown"));
    byte[] signingInput = DetachedJws.signingInput(encodedHeader, payload);
    boolean valid;
    try {
      valid = verifier(algorithm, key, crit).verify(header, signingInput, signature);
    } catch (JOSEException e) {
      throw new JwsVerificationException("Signature could not be verified", e);
    }
    if (!valid) {
      throw new JwsVerificationException("Signature does not match the message");
    }

    if (replayCache != null) {
      Instant base = issuedAt.orElse(clock.instant());
      // Keyed on the signed content, not the signature: an ECDSA signature can be altered into a
      // second valid one for the same message, which would otherwise pass as new.
      String id = Base64URL.encode(sha256(signingInput)).toString();
      if (!replayCache.firstSeen(id, base.plus(maxAge).plus(clockSkew))) {
        throw new JwsVerificationException("Signature was already used");
      }
    }
    Map<String, Object> custom = new HashMap<>(header.getCustomParams());
    return new VerifiedSignature(kid, algorithm, issuedAt, custom);
  }

  private static byte[] sha256(byte[] data) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(data);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  private Optional<Instant> issuedAt(JWSHeader header, Set<String> crit)
      throws JwsVerificationException {
    if (issuedAtHeader == null) {
      return Optional.empty();
    }
    Object value = header.getCustomParam(issuedAtHeader);
    if (!(value instanceof Number) || !crit.contains(issuedAtHeader)) {
      throw new JwsVerificationException("Signature lacks a signing time");
    }
    Instant iat = Instant.ofEpochSecond(((Number) value).longValue());
    Instant now = clock.instant();
    if (iat.isAfter(now.plus(clockSkew))) {
      throw new JwsVerificationException("Signature is dated in the future");
    }
    if (iat.plus(maxAge).plus(clockSkew).isBefore(now)) {
      throw new JwsVerificationException("Signature is too old");
    }
    return Optional.of(iat);
  }

  private static JWSVerifier verifier(JwsAlgorithm algorithm, PublicKey key, Set<String> crit)
      throws JwsVerificationException, JOSEException {
    // The critical headers were checked above, so the library is told they are handled.
    Set<String> handled = new HashSet<>(crit);
    if (algorithm == JwsAlgorithm.ES256) {
      if (!(key instanceof ECPublicKey ec)) {
        throw new JwsVerificationException("Signing key does not suit the algorithm");
      }
      return new ECDSAVerifier(ec, handled);
    }
    if (!(key instanceof RSAPublicKey rsa)) {
      throw new JwsVerificationException("Signing key does not suit the algorithm");
    }
    if (rsa.getModulus().bitLength() < MIN_RSA_KEY_BITS) {
      throw new JwsVerificationException("Signing key is too weak");
    }
    return new RSASSAVerifier(rsa, handled);
  }

  /** Builder for {@link DetachedJwsVerifier}. */
  public static final class Builder {
    private final PublicKeyResolver keys;
    private Set<JwsAlgorithm> algorithms = EnumSet.allOf(JwsAlgorithm.class);
    private String issuedAtHeader = "iat";
    private Set<String> requiredHeaders = Set.of();
    private Set<String> optionalCritical = Set.of();
    private Duration maxAge = Duration.ofMinutes(5);
    private Duration clockSkew = Duration.ofSeconds(30);
    private ReplayCache replayCache;
    private Clock clock = Clock.systemUTC();

    private Builder(PublicKeyResolver keys) {
      if (keys == null) {
        throw new IllegalArgumentException("a key resolver is required");
      }
      this.keys = keys;
    }

    /** Algorithms to accept; default PS256 and ES256. */
    public Builder allowedAlgorithms(JwsAlgorithm... values) {
      if (values.length == 0) {
        throw new IllegalArgumentException("at least one algorithm is required");
      }
      this.algorithms = EnumSet.of(values[0], values);
      return this;
    }

    /**
     * Header carrying the signing time in seconds; default {@code iat}. It must be present and
     * critical. Null disables the time check.
     */
    public Builder issuedAtHeader(String name) {
      this.issuedAtHeader = name;
      return this;
    }

    /** Headers that must be present and listed in {@code crit}. */
    public Builder requiredHeaders(String... names) {
      this.requiredHeaders = Set.of(names);
      return this;
    }

    /** Further critical headers the caller understands but does not require. */
    public Builder optionalCriticalHeaders(String... names) {
      this.optionalCritical = Set.of(names);
      return this;
    }

    /** How old a signature may be; default 5 minutes. */
    public Builder maxAge(Duration value) {
      this.maxAge = value;
      return this;
    }

    /** Tolerated difference between clocks; default 30 seconds. */
    public Builder clockSkew(Duration value) {
      this.clockSkew = value;
      return this;
    }

    /** Rejects signatures seen before. Off unless set. */
    public Builder replayCache(ReplayCache value) {
      this.replayCache = value;
      return this;
    }

    /** Clock for the time checks; for tests. */
    public Builder clock(Clock value) {
      this.clock = value;
      return this;
    }

    /** Builds the verifier. */
    public DetachedJwsVerifier build() {
      return new DetachedJwsVerifier(this);
    }
  }
}
