package com.khatechlabs.payeematch.security.jws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.TestPki;
import com.khatechlabs.payeematch.security.TestPki.MutableClock;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.util.Base64URL;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Signing and every reason a detached signature must be rejected.
 *
 * @author Navjyot Joshi
 */
class DetachedJwsTest {

  private static final String ISS = "http://openbanking.org.uk/iss";
  private static final String IAT = "http://openbanking.org.uk/iat";
  private static final byte[] BODY =
      "{\"name\":\"Jane Doe\",\"accountType\":\"Personal\"}".getBytes(StandardCharsets.UTF_8);
  private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

  private static KeyPair rsa;
  private static KeyPair ec;
  private static KeyPair other;

  @BeforeAll
  static void keys() throws Exception {
    rsa = TestPki.rsa();
    ec = TestPki.ec();
    other = TestPki.rsa();
  }

  private static PublicKeyResolver resolver() {
    Map<String, PublicKey> keys = Map.of("rsa", rsa.getPublic(), "ec", ec.getPublic());
    return kid -> Optional.ofNullable(keys.get(kid));
  }

  private static DetachedJwsSigner.Builder signer(KeyPair keys, JwsAlgorithm alg, String kid) {
    return DetachedJwsSigner.builder(keys.getPrivate(), alg, kid)
        .issuedAtHeader(IAT)
        .criticalHeader(ISS, "org-1/software-1")
        .clock(new MutableClock(NOW));
  }

  private static DetachedJwsVerifier.Builder verifier() {
    return DetachedJwsVerifier.builder(resolver())
        .issuedAtHeader(IAT)
        .requiredHeaders(ISS)
        .clock(new MutableClock(NOW.plusSeconds(10)));
  }

  private static void rejected(String jws, String reason) {
    rejected(verifier().build(), jws, BODY, reason);
  }

  private static void rejected(
      DetachedJwsVerifier v, String jws, byte[] body, String reasonFragment) {
    JwsVerificationException e =
        assertThrows(JwsVerificationException.class, () -> v.verify(jws, body));
    assertTrue(e.getMessage().contains(reasonFragment), "expected '" + reasonFragment + "': " + e);
    assertFalse(e.getMessage().contains("Jane"), "message must not contain the body");
  }

  @Test
  void ps256AndEs256SignaturesVerify() throws Exception {
    for (Object[] c :
        new Object[][] {{rsa, JwsAlgorithm.PS256, "rsa"}, {ec, JwsAlgorithm.ES256, "ec"}}) {
      String jws = signer((KeyPair) c[0], (JwsAlgorithm) c[1], (String) c[2]).build().sign(BODY);
      assertTrue(jws.contains(".."), jws);
      DetachedJwsVerifier.VerifiedSignature v = verifier().build().verify(jws, BODY);
      assertEquals(c[2], v.kid());
      assertEquals(c[1], v.algorithm());
      assertEquals(Optional.of(NOW), v.issuedAt());
      assertEquals("org-1/software-1", v.headers().get(ISS));
    }
  }

  @Test
  void headerIsUnencodedPayloadWithCriticalParams() throws Exception {
    String jws = signer(rsa, JwsAlgorithm.PS256, "rsa").build().sign(BODY);
    JWSHeader header = JWSHeader.parse(new Base64URL(jws.substring(0, jws.indexOf('.'))));
    assertFalse(header.isBase64URLEncodePayload());
    assertEquals(Set.of("b64", IAT, ISS), header.getCriticalParams());
  }

  @Test
  void changedBodyWrongKeyOrUnknownKidIsRejected() throws Exception {
    String jws = signer(rsa, JwsAlgorithm.PS256, "rsa").build().sign(BODY);
    byte[] changed = BODY.clone();
    changed[3] = 'X';
    rejected(verifier().build(), jws, changed, "does not match");

    rejected(signer(other, JwsAlgorithm.PS256, "rsa").build().sign(BODY), "does not match");
    rejected(signer(rsa, JwsAlgorithm.PS256, "nobody").build().sign(BODY), "unknown");
  }

  @Test
  void algorithmOutsideTheAllowListIsRejected() throws Exception {
    String ps256 = signer(rsa, JwsAlgorithm.PS256, "rsa").build().sign(BODY);
    rejected(verifier().allowedAlgorithms(JwsAlgorithm.ES256).build(), ps256, BODY, "not allowed");

    // RS256, HS256 and "none" are never accepted.
    JWSHeader rs256 = unencoded(JWSAlgorithm.RS256).build();
    String encoded = rs256.toBase64URL().toString();
    Base64URL sig =
        new RSASSASigner(rsa.getPrivate()).sign(rs256, DetachedJws.signingInput(encoded, BODY));
    rejected(encoded + ".." + sig, "not allowed");

    JWSHeader hs256 = unencoded(JWSAlgorithm.HS256).build();
    String hsEncoded = hs256.toBase64URL().toString();
    Base64URL mac =
        new MACSigner(new byte[32]).sign(hs256, DetachedJws.signingInput(hsEncoded, BODY));
    rejected(hsEncoded + ".." + mac, "not allowed");

    String none =
        Base64URL.encode("{\"alg\":\"none\",\"kid\":\"rsa\",\"b64\":false,\"crit\":[\"b64\"]}")
            .toString();
    rejected(none + "..AAAA", "malformed");
  }

  private static JWSHeader.Builder unencoded(JWSAlgorithm alg) {
    return new JWSHeader.Builder(alg)
        .keyID("rsa")
        .base64URLEncodePayload(false)
        .customParam(IAT, NOW.getEpochSecond())
        .customParam(ISS, "org-1/software-1")
        .criticalParams(Set.of("b64", IAT, ISS));
  }

  @Test
  void encodedPayloadIsRejected() throws Exception {
    JWSObject normal =
        new JWSObject(
            new JWSHeader.Builder(JWSAlgorithm.PS256)
                .keyID("rsa")
                .customParam(IAT, NOW.getEpochSecond())
                .customParam(ISS, "x")
                .criticalParams(Set.of(IAT, ISS))
                .build(),
            new Payload(BODY));
    normal.sign(new RSASSASigner(rsa.getPrivate()));
    rejected(normal.serialize(true), "b64=false");
  }

  @Test
  void unknownOrMissingCriticalHeadersAreRejected() throws Exception {
    rejected(
        signer(rsa, JwsAlgorithm.PS256, "rsa").criticalHeader("x-unknown", 1).build().sign(BODY),
        "unsupported critical header");
    String withoutIss =
        DetachedJwsSigner.builder(rsa.getPrivate(), JwsAlgorithm.PS256, "rsa")
            .issuedAtHeader(IAT)
            .clock(new MutableClock(NOW))
            .build()
            .sign(BODY);
    rejected(withoutIss, "required header");
    String withoutIat =
        signer(rsa, JwsAlgorithm.PS256, "rsa").issuedAtHeader(null).build().sign(BODY);
    rejected(withoutIat, "signing time");
  }

  @Test
  void staleOrFutureSignaturesAreRejected() throws Exception {
    DetachedJwsSigner signer = signer(rsa, JwsAlgorithm.PS256, "rsa").build();
    String jws = signer.sign(BODY);
    rejected(
        verifier().clock(new MutableClock(NOW.plus(Duration.ofMinutes(6)))).build(),
        jws,
        BODY,
        "too old");
    rejected(
        verifier().clock(new MutableClock(NOW.minus(Duration.ofMinutes(1)))).build(),
        jws,
        BODY,
        "future");
  }

  @Test
  void replayIsRejected() throws Exception {
    DetachedJwsVerifier v =
        verifier().replayCache(new InMemoryReplayCache(10, new MutableClock(NOW))).build();
    String jws = signer(rsa, JwsAlgorithm.PS256, "rsa").build().sign(BODY);
    v.verify(jws, BODY);
    rejected(v, jws, BODY, "already used");
  }

  @Test
  void alteredEcdsaSignatureOfTheSameMessageIsStillAReplay() throws Exception {
    DetachedJwsVerifier v =
        verifier().replayCache(new InMemoryReplayCache(10, new MutableClock(NOW))).build();
    String first = signer(ec, JwsAlgorithm.ES256, "ec").build().sign(BODY);
    String altered = malleate(first);
    assertNotEquals(first, altered);
    // The altered signature is valid on its own: only the replay check stops it.
    verifier().build().verify(altered, BODY);
    v.verify(first, BODY);
    rejected(v, altered, BODY, "already used");
  }

  /** ECDSA malleability: (r, s) and (r, n - s) are both valid signatures of the same input. */
  private static String malleate(String jws) {
    BigInteger n =
        new BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16);
    int dot = jws.lastIndexOf('.');
    byte[] sig = Base64.getUrlDecoder().decode(jws.substring(dot + 1));
    BigInteger s = new BigInteger(1, Arrays.copyOfRange(sig, 32, 64));
    byte[] flipped = n.subtract(s).toByteArray();
    byte[] out = Arrays.copyOf(sig, 64);
    Arrays.fill(out, 32, 64, (byte) 0);
    int len = Math.min(flipped.length, 32);
    System.arraycopy(flipped, flipped.length - len, out, 64 - len, len);
    return jws.substring(0, dot + 1) + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
  }

  @Test
  void sameMessageSignedTwiceInOneSecondIsNotAReplay() throws Exception {
    DetachedJwsVerifier v =
        verifier().replayCache(new InMemoryReplayCache(10, new MutableClock(NOW))).build();
    DetachedJwsSigner signer = signer(ec, JwsAlgorithm.ES256, "ec").build();
    v.verify(signer.sign(BODY), BODY);
    v.verify(signer.sign(BODY), BODY);
  }

  @Test
  void withoutTheUniqueIdTheSameMessageInOneSecondIsAReplay() throws Exception {
    DetachedJwsVerifier v =
        verifier().replayCache(new InMemoryReplayCache(10, new MutableClock(NOW))).build();
    DetachedJwsSigner signer = signer(ec, JwsAlgorithm.ES256, "ec").uniqueIdHeader(null).build();
    v.verify(signer.sign(BODY), BODY);
    rejected(v, signer.sign(BODY), BODY, "already used");
  }

  @Test
  void uniqueIdIsNotCritical() throws Exception {
    String jws = signer(ec, JwsAlgorithm.ES256, "ec").build().sign(BODY);
    JWSHeader header = JWSHeader.parse(new Base64URL(jws.substring(0, jws.indexOf('.'))));
    assertTrue(header.getCustomParam("jti") instanceof String);
    assertFalse(header.getCriticalParams().contains("jti"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            DetachedJwsSigner.builder(ec.getPrivate(), JwsAlgorithm.ES256, "ec")
                .uniqueIdHeader("kid"));
  }

  @Test
  void fullReplayCacheFailsClosedUntilEntriesExpire() {
    MutableClock clock = new MutableClock(NOW);
    InMemoryReplayCache cache = new InMemoryReplayCache(2, clock);
    Instant expiry = NOW.plusSeconds(60);
    assertTrue(cache.firstSeen("a", expiry));
    assertTrue(cache.firstSeen("b", expiry));
    assertFalse(cache.firstSeen("c", expiry));
    clock.advance(Duration.ofSeconds(61));
    assertTrue(cache.firstSeen("c", expiry.plusSeconds(120)));
  }

  @Test
  void fullReplayCacheDoesNotForgetUnexpiredEntries() {
    MutableClock clock = new MutableClock(NOW);
    InMemoryReplayCache cache = new InMemoryReplayCache(3, clock);
    assertTrue(cache.firstSeen("a", NOW.plusSeconds(10)));
    assertTrue(cache.firstSeen("b", NOW.plusSeconds(20)));
    assertTrue(cache.firstSeen("c", NOW.plusSeconds(30)));
    clock.advance(Duration.ofSeconds(15));
    // Only "a" has expired: it makes room, and "b" and "c" are still replays.
    assertTrue(cache.firstSeen("d", NOW.plusSeconds(40)));
    assertFalse(cache.firstSeen("b", NOW.plusSeconds(40)));
    assertFalse(cache.firstSeen("c", NOW.plusSeconds(40)));
    // Full again with b, c and d: anything new is refused until "b" expires.
    assertFalse(cache.firstSeen("e", NOW.plusSeconds(40)));
    assertEquals(3, cache.size());
    clock.advance(Duration.ofSeconds(6));
    assertTrue(cache.firstSeen("e", NOW.plusSeconds(40)));
    assertFalse(cache.firstSeen("c", NOW.plusSeconds(40)));
  }

  @Test
  void replayCacheKeepsUpWithASteadyRateWhenSizedForIt() {
    MutableClock clock = new MutableClock(NOW);
    // 10 a second for 60 seconds, with entries valid for 30 seconds: 300 live at most.
    InMemoryReplayCache cache = new InMemoryReplayCache(310, clock);
    for (int s = 0; s < 60; s++) {
      for (int i = 0; i < 10; i++) {
        assertTrue(cache.firstSeen(s + "-" + i, clock.instant().plusSeconds(30)), s + "-" + i);
      }
      clock.advance(Duration.ofSeconds(1));
    }
    assertTrue(cache.size() <= 310, "size " + cache.size());
  }

  @Test
  void oversizedSignatureIsRejectedBeforeParsing() {
    String huge = "a".repeat(DetachedJwsVerifier.MAX_SIGNATURE_LENGTH) + "..b";
    rejected(huge, "Signature is too long");
  }

  @Test
  void shortRsaKeysAreRejected() throws Exception {
    java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("RSA");
    g.initialize(1024);
    KeyPair weak = g.generateKeyPair();
    JWSHeader header =
        new JWSHeader.Builder(JWSAlgorithm.PS256)
            .keyID("weak")
            .base64URLEncodePayload(false)
            .criticalParams(Set.of("b64", IAT, ISS))
            .customParam(IAT, NOW.getEpochSecond())
            .customParam(ISS, "org-1/software-1")
            .build();
    String encoded = header.toBase64URL().toString();
    // Signed with the JDK directly: the JOSE library refuses keys this short.
    java.security.Signature pss = java.security.Signature.getInstance("RSASSA-PSS");
    pss.setParameter(
        new java.security.spec.PSSParameterSpec(
            "SHA-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, 32, 1));
    pss.initSign(weak.getPrivate());
    pss.update(DetachedJws.signingInput(encoded, BODY));
    Base64URL sig = Base64URL.encode(pss.sign());
    String detached = encoded + ".." + sig;
    DetachedJwsVerifier v =
        DetachedJwsVerifier.builder(kid -> Optional.of(weak.getPublic()))
            .issuedAtHeader(IAT)
            .requiredHeaders(ISS)
            .clock(new MutableClock(NOW.plusSeconds(10)))
            .build();
    rejected(v, detached, BODY, "Signing key is too weak");
  }

  @Test
  void malformedSignaturesAreRejected() {
    for (String bad : new String[] {"", "abc", "a.b.c", "a..", "..b", "a...b"}) {
      rejected(bad, "");
    }
    assertThrows(JwsVerificationException.class, () -> verifier().build().verify(null, BODY));
  }

  @Test
  void signerRejectsReservedHeadersAndUnsuitableKeys() {
    assertThrows(
        IllegalArgumentException.class,
        () -> signer(rsa, JwsAlgorithm.PS256, "rsa").criticalHeader("alg", "none"));
    assertThrows(
        IllegalArgumentException.class,
        () -> DetachedJwsSigner.builder(ec.getPrivate(), JwsAlgorithm.PS256, "ec").build());
  }

  @Test
  void messageSigningStrategies() throws Exception {
    MessageSigning none = MessageSigning.none();
    assertEquals(Optional.empty(), none.sign(BODY));
    none.verify(BODY, Optional.empty());

    MessageSigning jws =
        MessageSigning.detachedJws(
            signer(rsa, JwsAlgorithm.PS256, "rsa").build(), verifier().build());
    Optional<String> signature = jws.sign(BODY);
    jws.verify(BODY, signature);
    assertThrows(JwsVerificationException.class, () -> jws.verify(BODY, Optional.empty()));
  }
}
