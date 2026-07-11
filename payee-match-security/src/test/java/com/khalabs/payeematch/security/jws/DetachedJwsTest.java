package com.khalabs.payeematch.security.jws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khalabs.payeematch.security.MessageSigning;
import com.khalabs.payeematch.security.TestPki;
import com.khalabs.payeematch.security.TestPki.MutableClock;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.util.Base64URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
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
    DetachedJwsSigner signer = signer(ec, JwsAlgorithm.ES256, "ec").build();
    String first = signer.sign(BODY);
    String second = signer.sign(BODY);
    assertNotEquals(first, second, "ECDSA signatures differ each time");
    v.verify(first, BODY);
    rejected(v, second, BODY, "already used");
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
