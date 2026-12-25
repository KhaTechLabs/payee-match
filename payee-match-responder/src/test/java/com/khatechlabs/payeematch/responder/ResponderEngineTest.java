package com.khatechlabs.payeematch.responder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.protocol.uk.UkCopResponder;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.InMemoryReplayCache;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.jws.JwsVerificationException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the UK responder engine: request checks, matching, signing and error answers.
 *
 * @author Navjyot Joshi
 */
class ResponderEngineTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final WireCodec CODEC =
      JacksonWireCodec.of(new Fixtures.TestCodec(), Fixtures.CheckRequest.class, JSON);
  private static final UkCopResponder RESPONDER =
      new UkCopResponder(PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build());

  private static ExecutorService pool;
  private static KeyPair requesterKeys;
  private static KeyPair responderKeys;

  private final List<CheckRecord> records = Collections.synchronizedList(new ArrayList<>());

  @BeforeAll
  static void setUp() throws Exception {
    pool = Executors.newFixedThreadPool(2);
    requesterKeys = Fixtures.ecKeys();
    responderKeys = Fixtures.ecKeys();
  }

  @AfterAll
  static void tearDown() {
    pool.shutdownNow();
  }

  private ResponderEngine.Builder proxy() {
    return ResponderEngine.builder(RESPONDER, Fixtures::lookup, CODEC)
        .mode(ResponderMode.PROXY)
        .listeners(List.of(records::add));
  }

  private static ResponderEngine.Inbound inbound(byte[] body) {
    return ResponderEngine.Inbound.of(body);
  }

  private static JsonNode json(ResponderEngine.Outbound out) {
    return JSON.readTree(out.body());
  }

  @Test
  void exactNameMatches() {
    ResponderEngine.Outbound out =
        proxy().build().handle(inbound(Fixtures.body("12345678", "Jonathan Smith", "personal")));

    assertThat(out.status()).isEqualTo(200);
    assertThat(out.contentType()).isEqualTo("application/json");
    assertThat(json(out).get("outcome").asString()).isEqualTo("MATCH");
    assertThat(records)
        .singleElement()
        .satisfies(
            r -> {
              assertThat(r.outcome()).contains(CheckOutcome.MATCH);
              assertThat(r.reasonCode()).isEmpty();
              assertThat(r.status()).isEqualTo(200);
            });
  }

  @Test
  void closeMatchReturnsRegisteredName() {
    ResponderEngine.Outbound out =
        proxy().build().handle(inbound(Fixtures.body("12345678", "Jonathon Smith", "personal")));

    JsonNode body = json(out);
    assertThat(body.get("outcome").asString()).isEqualTo("CLOSE_MATCH");
    assertThat(body.get("reasonCode").asString()).isEqualTo("MBAM");
    assertThat(body.get("accountName").asString()).isEqualTo("Jonathan Smith");
  }

  @Test
  void wrongTypeAndUnknownAccountAndOptOut() {
    ResponderEngine engine = proxy().build();

    assertThat(
            json(engine.handle(inbound(Fixtures.body("22222222", "Acme Trading Ltd", "personal"))))
                .get("reasonCode")
                .asString())
        .isEqualTo("BANM");
    assertThat(
            json(engine.handle(inbound(Fixtures.body("99999999", "Anyone", null))))
                .get("reasonCode")
                .asString())
        .isEqualTo("AC01");
    assertThat(
            json(engine.handle(inbound(Fixtures.body("33333333", "Jane Doe", null))))
                .get("reasonCode")
                .asString())
        .isEqualTo("OPTO");
    assertThat(
            json(engine.handle(inbound(Fixtures.body("12345678", "Peter Brown", null))))
                .get("reasonCode")
                .asString())
        .isEqualTo("ANNM");
  }

  @Test
  void malformedBodyIsAProblemThatDoesNotQuoteTheBody() {
    byte[] body = "{\"name\":\"Secret Person\",".getBytes(StandardCharsets.UTF_8);
    ResponderEngine.Outbound out = proxy().build().handle(inbound(body));

    assertThat(out.status()).isEqualTo(400);
    assertThat(out.contentType()).isEqualTo("application/problem+json");
    assertThat(new String(out.body(), StandardCharsets.UTF_8)).doesNotContain("Secret");
    assertThat(json(out).get("status").asInt()).isEqualTo(400);
    assertThat(records)
        .singleElement()
        .satisfies(
            r -> {
              assertThat(r.outcome()).isEmpty();
              assertThat(r.problem()).contains("Bad request");
            });
  }

  @Test
  void invalidAccountIsAProblem() {
    ResponderEngine.Outbound out =
        proxy().build().handle(inbound(Fixtures.body("1234", "Jonathan Smith", null)));
    assertThat(out.status()).isEqualTo(400);
  }

  @Test
  void oversizedBodyIsRejected() {
    ResponderEngine engine = proxy().maxBodyBytes(32).build();
    ResponderEngine.Outbound out = engine.handle(inbound(new byte[33]));
    assertThat(out.status()).isEqualTo(413);
  }

  @Test
  void gateTurnsRequestsAway() {
    List<Optional<String>> seen = new ArrayList<>();
    ResponderEngine engine =
        proxy()
            .requestGate(
                client -> {
                  seen.add(client);
                  return false;
                })
            .build();
    ResponderEngine.Outbound out =
        engine.handle(
            ResponderEngine.Inbound.of(Fixtures.body("12345678", "Jonathan Smith", null))
                .withForwardedClientId("bank-a"));

    assertThat(out.status()).isEqualTo(429);
    assertThat(seen).containsExactly(Optional.of("bank-a"));
    assertThat(records.get(0).clientId()).contains("bank-a");
  }

  @Test
  void slowLookupTimesOut() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    UkAccountDirectory slow =
        account -> {
          try {
            release.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          return Fixtures.lookup(account);
        };
    ResponderEngine engine =
        ResponderEngine.builder(RESPONDER, slow, CODEC)
            .mode(ResponderMode.PROXY)
            .lookupExecutor(pool, Duration.ofMillis(50))
            .build();
    try {
      ResponderEngine.Outbound out =
          engine.handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
      assertThat(out.status()).isEqualTo(503);
      assertThat(out.headers()).containsEntry("Retry-After", "1");
    } finally {
      release.countDown();
    }
  }

  @Test
  void failingLookupIsAnInternalErrorWithoutItsMessage() {
    UkAccountDirectory broken =
        account -> {
          throw new IllegalStateException("db password is hunter2");
        };
    for (ResponderEngine.Builder b :
        List.of(
            ResponderEngine.builder(RESPONDER, broken, CODEC),
            ResponderEngine.builder(RESPONDER, broken, CODEC)
                .lookupExecutor(pool, Duration.ofSeconds(2)))) {
      ResponderEngine.Outbound out =
          b.mode(ResponderMode.PROXY)
              .build()
              .handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
      assertThat(out.status()).isEqualTo(500);
      assertThat(new String(out.body(), StandardCharsets.UTF_8)).doesNotContain("hunter2");
    }
  }

  @Test
  void nullLookupIsAnInternalError() {
    UkAccountDirectory empty = account -> null;
    ResponderEngine.Outbound out =
        ResponderEngine.builder(RESPONDER, empty, CODEC)
            .mode(ResponderMode.PROXY)
            .build()
            .handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
    assertThat(out.status()).isEqualTo(500);
  }

  @Test
  void failingListenerDoesNotChangeTheAnswer() {
    ResponderEngine engine =
        proxy()
            .listeners(
                List.of(
                    r -> {
                      throw new IllegalStateException("boom");
                    },
                    records::add))
            .build();
    ResponderEngine.Outbound out =
        engine.handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
    assertThat(out.status()).isEqualTo(200);
    assertThat(records).hasSize(1);
  }

  @Test
  void recordsCarryAKeyedAccountReferenceButNoNames() {
    byte[] key = new byte[32];
    key[0] = 7;
    ResponderEngine engine = proxy().pseudonymiser(new AccountPseudonymiser(key)).build();
    engine.handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
    engine.handle(inbound(Fixtures.body("12345678", "Jon Smith", null)));

    assertThat(records).hasSize(2);
    String ref = records.get(0).accountReference().orElseThrow();
    assertThat(ref).hasSize(22).doesNotContain("12345678");
    assertThat(records.get(1).accountReference()).contains(ref);
    assertThat(records.get(0).toString()).doesNotContain("Smith").doesNotContain("12345678");
  }

  @Test
  void pseudonymiserRejectsShortKeys() {
    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalArgumentException.class, () -> new AccountPseudonymiser(new byte[16]));
    AccountPseudonymiser a = new AccountPseudonymiser(new byte[32]);
    byte[] other = new byte[32];
    other[31] = 1;
    AccountPseudonymiser b = new AccountPseudonymiser(other);
    UkAccount account = UkAccount.of("112233", "12345678");
    assertThat(a.reference(account)).isNotEqualTo(b.reference(account));
  }

  // --- direct mode ---

  private ResponderEngine direct() {
    return ResponderEngine.builder(RESPONDER, Fixtures::lookup, CODEC)
        .mode(ResponderMode.DIRECT)
        .accessTokenVerifier(
            (token, cert) -> token.equals("good-token") ? Optional.of("bank-b") : Optional.empty())
        .listeners(List.of(records::add))
        .build();
  }

  @Test
  void directModeNeedsAClientCertificate() {
    ResponderEngine.Outbound out =
        direct()
            .handle(
                ResponderEngine.Inbound.of(Fixtures.body("12345678", "Jonathan Smith", null))
                    .withAuthorization("Bearer good-token"));
    assertThat(out.status()).isEqualTo(401);
    assertThat(out.headers()).containsEntry("WWW-Authenticate", "Bearer");
  }

  @Test
  void directModeChecksTheToken() {
    X509Certificate cert = mock(X509Certificate.class);
    ResponderEngine engine = direct();
    for (String auth : List.of("Bearer bad-token", "Basic Zm9vOmJhcg==", "Bearer ", "bearer")) {
      ResponderEngine.Outbound out =
          engine.handle(
              ResponderEngine.Inbound.of(Fixtures.body("12345678", "Jonathan Smith", null))
                  .withAuthorization(auth)
                  .withClientCertificate(cert));
      assertThat(out.status()).as(auth).isEqualTo(401);
    }
    ResponderEngine.Outbound ok =
        engine.handle(
            ResponderEngine.Inbound.of(Fixtures.body("12345678", "Jonathan Smith", null))
                .withAuthorization("bearer good-token")
                .withClientCertificate(cert)
                .withForwardedClientId("spoofed"));
    assertThat(ok.status()).isEqualTo(200);
    assertThat(records.get(records.size() - 1).clientId()).contains("bank-b");
  }

  @Test
  void directModeWithoutTokenVerifierDoesNotBuild() {
    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalStateException.class,
        () ->
            ResponderEngine.builder(RESPONDER, Fixtures::lookup, CODEC)
                .mode(ResponderMode.DIRECT)
                .build());
    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalStateException.class,
        () -> ResponderEngine.builder(RESPONDER, Fixtures::lookup, CODEC).build());
  }

  // --- signatures ---

  private static MessageSigning responderSigning() {
    DetachedJwsSigner signer =
        DetachedJwsSigner.builder(responderKeys.getPrivate(), JwsAlgorithm.ES256, "responder")
            .build();
    DetachedJwsVerifier verifier =
        DetachedJwsVerifier.builder(
                kid ->
                    kid.equals("requester")
                        ? Optional.of(requesterKeys.getPublic())
                        : Optional.empty())
            .replayCache(new InMemoryReplayCache(1000, Clock.systemUTC()))
            .build();
    return MessageSigning.detachedJws(signer, verifier);
  }

  private static String signAsRequester(byte[] body) {
    return DetachedJwsSigner.builder(requesterKeys.getPrivate(), JwsAlgorithm.ES256, "requester")
        .build()
        .sign(body);
  }

  /** Signed messages, with signing keys not tied to requesters (a gateway does that). */
  private ResponderEngine.Builder signedProxy() {
    return proxy().messageSigning(responderSigning()).signerCheck(SignerCheck.anySigner());
  }

  /** Signing key "requester" belongs to {@code owner}. */
  private static SignerCheck ownedBy(String owner) {
    return SignerCheck.keyOwner(
        kid -> kid.equals("requester") ? Optional.of(owner) : Optional.empty());
  }

  private static ResponderEngine.Inbound signed(String clientId) {
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    ResponderEngine.Inbound in =
        ResponderEngine.Inbound.of(body).withSignature(signAsRequester(body));
    return clientId == null ? in : in.withForwardedClientId(clientId);
  }

  @Test
  void checkingSignaturesWithoutASignerCheckDoesNotBuild() {
    IllegalStateException e =
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalStateException.class, () -> proxy().messageSigning(responderSigning()).build());
    assertThat(e.getMessage()).contains("SignerCheck");
    // Without signatures there is nothing to tie to the requester.
    assertThat(proxy().build().mode()).isEqualTo(ResponderMode.PROXY);
  }

  @Test
  void aRequestSignedWithAnotherParticipantsKeyIsRefused() {
    ResponderEngine engine =
        proxy().messageSigning(responderSigning()).signerCheck(ownedBy("bank-a")).build();

    assertThat(engine.handle(signed("bank-a")).status()).isEqualTo(200);

    ResponderEngine.Outbound other = engine.handle(signed("bank-b"));
    assertThat(other.status()).isEqualTo(403);
    assertThat(json(other).get("detail").asString())
        .isEqualTo("Signing key does not belong to the requester");
    assertThat(other.headers()).containsKey("x-jws-signature");
    assertThat(records.get(records.size() - 1).clientId()).contains("bank-b");
    assertThat(records.get(records.size() - 1).outcome()).isEmpty();

    // A requester nobody named cannot own a key.
    assertThat(engine.handle(signed(null)).status()).isEqualTo(403);
  }

  @Test
  void directModeTiesTheKeyToTheAuthenticatedRequester() {
    X509Certificate cert = mock(X509Certificate.class);
    ResponderEngine.Builder b =
        ResponderEngine.builder(RESPONDER, Fixtures::lookup, CODEC)
            .mode(ResponderMode.DIRECT)
            .accessTokenVerifier(
                (token, c) -> token.equals("good-token") ? Optional.of("bank-b") : Optional.empty())
            .messageSigning(responderSigning());
    // The gateway's header cannot stand in for the authenticated requester.
    ResponderEngine.Inbound in =
        signed("bank-a").withAuthorization("Bearer good-token").withClientCertificate(cert);
    assertThat(b.signerCheck(ownedBy("bank-a")).build().handle(in).status()).isEqualTo(403);
    assertThat(
            b.signerCheck(ownedBy("bank-b"))
                .build()
                .handle(
                    signed("bank-a")
                        .withAuthorization("Bearer good-token")
                        .withClientCertificate(cert))
                .status())
        .isEqualTo(200);
  }

  @Test
  void aSignedHeaderCanNameTheRequester() {
    String iss = "http://openbanking.org.uk/iss";
    DetachedJwsVerifier verifier =
        DetachedJwsVerifier.builder(
                kid ->
                    kid.equals("requester")
                        ? Optional.of(requesterKeys.getPublic())
                        : Optional.empty())
            .requiredHeaders(iss)
            .build();
    DetachedJwsSigner responder =
        DetachedJwsSigner.builder(responderKeys.getPrivate(), JwsAlgorithm.ES256, "responder")
            .build();
    ResponderEngine engine =
        proxy()
            .messageSigning(MessageSigning.detachedJws(responder, verifier))
            .signerCheck(
                SignerCheck.header(
                    iss, value -> Optional.of(value.substring(0, value.indexOf('/')))))
            .build();
    DetachedJwsSigner requester =
        DetachedJwsSigner.builder(requesterKeys.getPrivate(), JwsAlgorithm.ES256, "requester")
            .criticalHeader(iss, "bank-a/software-1")
            .build();
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    ResponderEngine.Inbound in =
        ResponderEngine.Inbound.of(body).withSignature(requester.sign(body));

    assertThat(engine.handle(in.withForwardedClientId("bank-a")).status()).isEqualTo(200);
    byte[] body2 = Fixtures.body("12345678", "Jonathan Smith", "personal");
    assertThat(
            engine
                .handle(
                    ResponderEngine.Inbound.of(body2)
                        .withSignature(requester.sign(body2))
                        .withForwardedClientId("bank-b"))
                .status())
        .isEqualTo(403);
  }

  @Test
  void signerChecksRefuseWhatTheyCannotTell() {
    DetachedJwsVerifier.VerifiedSignature sig =
        new DetachedJwsVerifier.VerifiedSignature(
            "k1", JwsAlgorithm.ES256, Optional.empty(), java.util.Map.of("iss", 42));
    assertThat(SignerCheck.anySigner().allows(Optional.empty(), sig)).isTrue();
    assertThat(SignerCheck.keyOwner(kid -> null).allows(Optional.of("bank-a"), sig)).isFalse();
    assertThat(SignerCheck.keyOwner(kid -> Optional.of("bank-a")).allows(Optional.empty(), sig))
        .isFalse();
    assertThat(
            SignerCheck.keyOwner(kid -> Optional.of("bank-a")).allows(Optional.of("bank-a"), sig))
        .isTrue();
    // A header that is not text, or missing, names no one.
    assertThat(
            SignerCheck.header("iss", v -> Optional.of("bank-a"))
                .allows(Optional.of("bank-a"), sig))
        .isFalse();
    assertThat(
            SignerCheck.header("sub", v -> Optional.of("bank-a"))
                .allows(Optional.of("bank-a"), sig))
        .isFalse();
    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalArgumentException.class, () -> SignerCheck.header(" ", v -> Optional.empty()));
  }

  @Test
  void signedRequestGetsASignedAnswer() throws Exception {
    ResponderEngine engine = signedProxy().build();
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    ResponderEngine.Outbound out =
        engine.handle(ResponderEngine.Inbound.of(body).withSignature(signAsRequester(body)));

    assertThat(out.status()).isEqualTo(200);
    String signature = out.headers().get("x-jws-signature");
    assertThat(signature).isNotNull();
    DetachedJwsVerifier.builder(
            kid ->
                kid.equals("responder") ? Optional.of(responderKeys.getPublic()) : Optional.empty())
        .build()
        .verify(signature, out.body());
  }

  @Test
  void unsignedTamperedAndReplayedRequestsAreRejected() throws JwsVerificationException {
    ResponderEngine engine = signedProxy().build();
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    String signature = signAsRequester(body);

    ResponderEngine.Outbound unsigned = engine.handle(inbound(body));
    assertThat(unsigned.status()).isEqualTo(400);
    assertThat(json(unsigned).get("title").asString()).isEqualTo("Invalid signature");
    // Errors are signed too, so the requester can trust them.
    assertThat(unsigned.headers()).containsKey("x-jws-signature");

    byte[] tampered = Fixtures.body("12345678", "Jonathan Smyth", null);
    assertThat(
            engine.handle(ResponderEngine.Inbound.of(tampered).withSignature(signature)).status())
        .isEqualTo(400);

    assertThat(engine.handle(ResponderEngine.Inbound.of(body).withSignature(signature)).status())
        .isEqualTo(200);
    ResponderEngine.Outbound replay =
        engine.handle(ResponderEngine.Inbound.of(body).withSignature(signature));
    assertThat(replay.status()).isEqualTo(400);
    assertThat(json(replay).get("detail").asString()).contains("already used");
  }

  @Test
  void customSignatureHeader() {
    ResponderEngine engine = signedProxy().signatureHeader("x-sig").build();
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    ResponderEngine.Outbound out =
        engine.handle(ResponderEngine.Inbound.of(body).withSignature(signAsRequester(body)));
    assertThat(out.headers()).containsKey("x-sig").doesNotContainKey("x-jws-signature");
  }

  @Test
  void auditLineCannotBeForgedByTheClientId() {
    ch.qos.logback.classic.Logger audit =
        (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("payeematch.audit");
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
        new ch.qos.logback.core.read.ListAppender<>();
    appender.start();
    audit.addAppender(appender);
    try {
      new LoggingResponderListener()
          .onCheck(
              new CheckRecord(
                  java.time.Instant.EPOCH,
                  Optional.of("bank\n\"x\"=1"),
                  200,
                  Optional.of(CheckOutcome.CLOSE_MATCH),
                  Optional.of("MBAM"),
                  Optional.of("ref"),
                  Optional.empty(),
                  Duration.ofMillis(3)));
    } finally {
      audit.detachAppender(appender);
    }
    assertThat(appender.list)
        .singleElement()
        .extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
        .isEqualTo(
            "check at=1970-01-01T00:00:00Z status=200 outcome=CLOSE_MATCH reason=MBAM"
                + " client=\"bank__x_=1\" account=ref ms=3");
  }

  @Test
  void lookupResultsMapToReasonCodes() {
    UkAccountDirectory secondary = account -> AccountLookup.secondaryReferenceNotFound();
    ResponderEngine.Outbound out =
        ResponderEngine.builder(RESPONDER, secondary, CODEC)
            .mode(ResponderMode.PROXY)
            .build()
            .handle(inbound(Fixtures.body("12345678", "Jonathan Smith", null)));
    assertThat(json(out).get("reasonCode").asString()).isEqualTo("IVCR");
  }
}
