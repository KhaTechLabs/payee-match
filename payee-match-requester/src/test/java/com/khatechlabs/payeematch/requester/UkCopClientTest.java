package com.khatechlabs.payeematch.requester;

import static com.khatechlabs.payeematch.requester.Fixtures.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Checks sent over HTTP to a local responder that signs its answers.
 *
 * @author Navjyot Joshi
 */
class UkCopClientTest {

  private static final HttpClient HTTP =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
  private static final ClientWireCodec CODEC =
      JacksonClientWireCodec.of(
          new Fixtures.TestCodec(), Fixtures.CheckResponse.class, StubResponder.JSON);

  private static KeyPair requesterKeys;
  private static KeyPair responderKeys;

  private StubResponder responder;
  private UkCopClient client;

  @BeforeAll
  static void keys() throws Exception {
    requesterKeys = Fixtures.ecKeys();
    responderKeys = Fixtures.ecKeys();
  }

  @BeforeEach
  void start() throws Exception {
    responder =
        new StubResponder(
            DetachedJwsSigner.builder(responderKeys.getPrivate(), JwsAlgorithm.ES256, "responder")
                .build(),
            DetachedJwsVerifier.builder(
                    kid ->
                        kid.equals("requester")
                            ? Optional.of(requesterKeys.getPublic())
                            : Optional.empty())
                .build());
  }

  @AfterEach
  void stop() {
    if (client != null) {
      client.close();
    }
    responder.close();
  }

  private static MessageSigning signing() {
    return MessageSigning.detachedJws(
        DetachedJwsSigner.builder(requesterKeys.getPrivate(), JwsAlgorithm.ES256, "requester")
            .build(),
        DetachedJwsVerifier.builder(
                kid ->
                    kid.equals("responder")
                        ? Optional.of(responderKeys.getPublic())
                        : Optional.empty())
            .build());
  }

  private UkCopClient client(Consumer<UkCopClient.Builder> customise) {
    UkCopClient.Builder b =
        UkCopClient.builder(
                HTTP, ParticipantDirectory.fixed(responder.participant("bank-b")), CODEC)
            .messageSigning(signing())
            .backoff(Duration.ZERO);
    customise.accept(b);
    client = b.build();
    return client;
  }

  private UkCopClient client() {
    return client(b -> {});
  }

  // --- Answers -----------------------------------------------------------------------------

  @Test
  void matchingNameIsConfirmed() {
    VerificationResult r =
        client().verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertTrue(r.answered());
    assertEquals(Optional.of("bank-b"), r.participantId());
    assertEquals(1, r.attempts());
    assertFalse(r.fromCache());
  }

  @Test
  void closeMatchReturnsTheRegisteredName() {
    VerificationResult r =
        client().verify(request("12345678", "Jonathon Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
    assertEquals(Optional.of("MBAM"), r.reasonCode());
    assertEquals(Optional.of("Jonathan Smith"), r.accountName());
  }

  @Test
  void toStringLeavesOutTheName() {
    VerificationResult r =
        client().verify(request("12345678", "Jonathon Smith", AccountType.PERSONAL));
    assertFalse(r.toString().contains("Jonathan"), r.toString());
    assertTrue(r.toString().contains("MBAM"));
  }

  @Test
  void requestCarriesSignatureInteractionIdAndFixedHeaders() {
    client(b -> b.header("x-participant-id", "bank-a"))
        .verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    StubResponder.Received in = responder.received.get(0);
    assertNotNull(in.header("x-jws-signature"));
    assertNotNull(in.header("x-fapi-interaction-id"));
    assertEquals("bank-a", in.header("x-participant-id"));
    assertEquals("application/json", in.header("Content-Type"));
    String json = new String(in.body(), StandardCharsets.UTF_8);
    assertTrue(json.contains("\"accountNumber\":\"12345678\""), json);
  }

  @Test
  void accountWithoutParticipantIsNotPossibleWithoutCallingAnyone() {
    client =
        UkCopClient.builder(HTTP, sortCode -> Optional.empty(), CODEC)
            .messageSigning(signing())
            .build();
    VerificationResult r =
        client.verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.NOT_POSSIBLE, r.outcome());
    assertEquals(Optional.of(VerificationFailure.NOT_IN_DIRECTORY), r.failure());
    assertEquals(0, r.attempts());
    assertTrue(responder.received.isEmpty());
  }

  @Test
  void failingDirectoryIsNotPossible() {
    client =
        UkCopClient.builder(
                HTTP,
                sortCode -> {
                  throw new IllegalStateException("directory down");
                },
                CODEC)
            .messageSigning(signing())
            .build();
    VerificationResult r = client.verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.DIRECTORY_UNAVAILABLE), r.failure());
  }

  // --- Signatures --------------------------------------------------------------------------

  @Test
  void answerWithWrongSignatureIsRejected() {
    responder.then(
        (ex, in) -> {
          byte[] body = "{\"outcome\":\"MATCH\"}".getBytes(StandardCharsets.UTF_8);
          ex.getResponseHeaders()
              .add(
                  "x-jws-signature",
                  DetachedJwsSigner.builder(
                          responderKeys.getPrivate(), JwsAlgorithm.ES256, "responder")
                      .build()
                      .sign("{\"outcome\":\"NO_MATCH\"}".getBytes(StandardCharsets.UTF_8)));
          StubResponder.send(ex, 200, body);
        });
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.INVALID_SIGNATURE), r.failure());
    assertEquals(CheckOutcome.NOT_POSSIBLE, r.outcome());
  }

  @Test
  void unsignedAnswerIsRejected() {
    responder.then(
        (ex, in) ->
            StubResponder.send(
                ex, 200, "{\"outcome\":\"MATCH\"}".getBytes(StandardCharsets.UTF_8)));
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.INVALID_SIGNATURE), r.failure());
  }

  @Test
  void unsignedAnswerIsAcceptedWhenSigningIsOff() throws Exception {
    responder.close();
    responder = new StubResponder(null, null);
    VerificationResult r =
        client(b -> b.messageSigning(MessageSigning.none()))
            .verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(null, responder.received.get(0).header("x-jws-signature"));
  }

  @Test
  void signingMustBeChosen() {
    UkCopClient.Builder b =
        UkCopClient.builder(HTTP, ParticipantDirectory.fixed(responder.participant("x")), CODEC);
    IllegalStateException e = assertThrows(IllegalStateException.class, b::build);
    assertTrue(e.getMessage().contains("MessageSigning.none()"));
  }

  // --- Errors and retries ------------------------------------------------------------------

  @Test
  void unavailableResponderIsRetriedWithTheSameInteractionId() {
    responder.thenStatus(503, null);
    VerificationResult r =
        client().verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(2, r.attempts());
    assertEquals(2, responder.received.size());
    String first = responder.received.get(0).header("x-fapi-interaction-id");
    assertEquals(first, responder.received.get(1).header("x-fapi-interaction-id"));
    assertEquals(first, r.interactionId());
    assertNotEquals(
        responder.received.get(0).header("x-jws-signature"),
        responder.received.get(1).header("x-jws-signature"));
  }

  @Test
  void responderErrorAfterAllAttemptsIsNotPossible() {
    responder.thenStatus(503, null).thenStatus(503, null).thenStatus(503, null);
    VerificationResult r =
        client(b -> b.maxAttempts(3)).verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.RESPONDER_ERROR), r.failure());
    assertEquals(3, r.attempts());
    assertEquals(Optional.of(503), r.problem().map(p -> p.status()));
  }

  @Test
  void rateLimitedRequestIsRetriedAfterRetryAfter() {
    responder.thenStatus(429, null, "Retry-After", "0");
    VerificationResult r =
        client().verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(2, r.attempts());
  }

  @Test
  void retryAfterBeyondTheDeadlineStops() {
    responder.thenStatus(429, null, "Retry-After", "60");
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.RATE_LIMITED), r.failure());
    assertEquals(1, r.attempts());
  }

  @Test
  void rejectedRequestIsNotRetriedAndKeepsOnlyTheProblemTitle() {
    responder.thenStatus(
        400,
        "{\"title\":\"Bad request\",\"status\":400,\"detail\":\"Name Jonathan is odd\"}",
        "Content-Type",
        "application/problem+json");
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.REJECTED), r.failure());
    assertEquals(1, responder.received.size());
    assertEquals("Bad request", r.problem().orElseThrow().title());
    assertTrue(r.problem().orElseThrow().detail().isEmpty());
  }

  @Test
  void slowResponderTimesOutWithinTheDeadline() {
    StubResponder.Behaviour slow =
        (ex, in) -> {
          try {
            Thread.sleep(3_000);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        };
    responder.then(slow).then(slow);
    long start = System.nanoTime();
    VerificationResult r =
        client(b -> b.attemptTimeout(Duration.ofMillis(300)).deadline(Duration.ofMillis(800)))
            .verify(request("12345678", "Jane", AccountType.PERSONAL));
    Duration took = Duration.ofNanos(System.nanoTime() - start);
    assertEquals(Optional.of(VerificationFailure.TIMEOUT), r.failure());
    assertEquals(2, r.attempts());
    assertTrue(took.compareTo(Duration.ofMillis(1_500)) < 0, "took " + took);
  }

  @Test
  void refusedConnectionIsNotPossible() throws Exception {
    int port;
    try (ServerSocket s = new ServerSocket(0)) {
      port = s.getLocalPort();
    }
    client =
        UkCopClient.builder(
                HTTP,
                ParticipantDirectory.fixed(
                    Participant.of("gone", "http://127.0.0.1:" + port + "/cop")),
                CODEC)
            .messageSigning(signing())
            .backoff(Duration.ZERO)
            .build();
    VerificationResult r = client.verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.CONNECTION_FAILED), r.failure());
    assertEquals(2, r.attempts());
  }

  @Test
  void oversizedAnswerIsInvalid() {
    responder.thenStatus(200, "x".repeat(70_000));
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), r.failure());
    assertEquals(1, r.attempts());
  }

  @Test
  void unreadableAnswerIsInvalid() {
    responder.then(
        (ex, in) -> responder.sendSigned(ex, "not json".getBytes(StandardCharsets.UTF_8)));
    VerificationResult r = client().verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), r.failure());
  }

  // --- Authorisation -----------------------------------------------------------------------

  /** Hands out numbered tokens and counts invalidations. */
  private static final class CountingTokens implements AuthorizationProvider {
    final AtomicInteger issued = new AtomicInteger();
    final AtomicInteger invalidated = new AtomicInteger();

    @Override
    public Optional<String> authorization(Participant participant) {
      return Optional.of("Bearer t-" + issued.incrementAndGet());
    }

    @Override
    public void invalidate(Participant participant) {
      invalidated.incrementAndGet();
    }
  }

  @Test
  void rejectedTokenIsRenewedOnce() {
    CountingTokens tokens = new CountingTokens();
    responder.thenStatus(401, null);
    VerificationResult r =
        client(b -> b.authorization(tokens).maxAttempts(1))
            .verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(1, tokens.invalidated.get());
    assertEquals("Bearer t-1", responder.received.get(0).header("Authorization"));
    assertEquals("Bearer t-2", responder.received.get(1).header("Authorization"));
  }

  @Test
  void tokenRejectedTwiceIsUnauthorized() {
    CountingTokens tokens = new CountingTokens();
    responder.thenStatus(401, null).thenStatus(401, null);
    VerificationResult r =
        client(b -> b.authorization(tokens))
            .verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.UNAUTHORIZED), r.failure());
    assertEquals(2, r.attempts());
  }

  @Test
  void missingCredentialStopsBeforeSending() {
    VerificationResult r =
        client(
                b ->
                    b.authorization(
                        p -> {
                          throw new IllegalStateException("token endpoint down");
                        }))
            .verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.AUTHORIZATION_FAILED), r.failure());
    assertTrue(responder.received.isEmpty());
  }

  // --- Circuit breaker ---------------------------------------------------------------------

  @Test
  void circuitOpensAfterFailuresAndClosesAfterATrial() {
    Fixtures.MutableClock clock = new Fixtures.MutableClock(Instant.parse("2026-12-01T10:00:00Z"));
    responder.thenStatus(503, null).thenStatus(503, null);
    UkCopClient c =
        client(b -> b.maxAttempts(1).circuitBreaker(2, Duration.ofSeconds(30)).clock(clock));
    PayeeCheckRequest req = request("12345678", "Jonathan Smith", AccountType.PERSONAL);

    assertEquals(Optional.of(VerificationFailure.RESPONDER_ERROR), c.verify(req).failure());
    assertEquals(Optional.of(VerificationFailure.RESPONDER_ERROR), c.verify(req).failure());
    assertTrue(c.isCircuitOpen("bank-b"));

    VerificationResult blocked = c.verify(req);
    assertEquals(Optional.of(VerificationFailure.CIRCUIT_OPEN), blocked.failure());
    assertEquals(0, blocked.attempts());
    assertEquals(2, responder.received.size());

    clock.advance(Duration.ofSeconds(31));
    assertEquals(CheckOutcome.MATCH, c.verify(req).outcome());
    assertFalse(c.isCircuitOpen("bank-b"));
  }

  @Test
  void rejectedRequestsDoNotOpenTheCircuit() {
    for (int i = 0; i < 3; i++) {
      responder.thenStatus(400, null);
    }
    UkCopClient c = client(b -> b.circuitBreaker(2, Duration.ofSeconds(30)));
    for (int i = 0; i < 3; i++) {
      c.verify(request("12345678", "Jane", AccountType.PERSONAL));
    }
    assertFalse(c.isCircuitOpen("bank-b"));
  }

  // --- Async, batch, cache, listeners ------------------------------------------------------

  @Test
  void batchKeepsTheOrderOfRequests() {
    List<PayeeCheckRequest> requests =
        List.of(
            request("12345678", "Jonathan Smith", AccountType.PERSONAL),
            request("22222222", "Acme Trading Ltd", AccountType.BUSINESS),
            request("99999999", "Nobody", AccountType.PERSONAL),
            request("12345678", "Somebody Else", AccountType.PERSONAL),
            request("33333333", "Jane Doe", AccountType.PERSONAL));
    List<VerificationResult> results = client().verifyBatch(requests, 2);
    assertEquals(
        List.of(
            CheckOutcome.MATCH,
            CheckOutcome.MATCH,
            CheckOutcome.NO_MATCH,
            CheckOutcome.NO_MATCH,
            CheckOutcome.NO_MATCH),
        results.stream().map(VerificationResult::outcome).toList());
    assertEquals(Optional.of("AC01"), results.get(2).reasonCode());
    assertEquals(Optional.of("OPTO"), results.get(4).reasonCode());
  }

  @Test
  void asyncCheckCompletes() {
    VerificationResult r =
        client().verifyAsync(request("12345678", "Jonathan Smith", AccountType.PERSONAL)).join();
    assertEquals(CheckOutcome.MATCH, r.outcome());
  }

  @Test
  void asyncCheckWithoutCapacityIsBusy() {
    ExecutorService closed = Executors.newSingleThreadExecutor();
    closed.shutdown();
    VerificationResult r =
        client(b -> b.executor(closed))
            .verifyAsync(request("12345678", "Jane", AccountType.PERSONAL))
            .join();
    assertEquals(Optional.of(VerificationFailure.BUSY), r.failure());
  }

  @Test
  void verifiedPairCacheReusesMatchesOnly() {
    VerifiedPairCache cache = VerifiedPairCache.builder(new byte[32]).build();
    UkCopClient c = client(b -> b.verifiedPairCache(cache));

    assertFalse(c.verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL)).fromCache());
    VerificationResult again =
        c.verify(request("12345678", "  JONATHAN   smith ", AccountType.PERSONAL));
    assertTrue(again.fromCache());
    assertEquals(CheckOutcome.MATCH, again.outcome());
    assertEquals(0, again.attempts());
    assertEquals(1, responder.received.size());

    c.verify(request("12345678", "Jonathon Smith", AccountType.PERSONAL));
    c.verify(request("12345678", "Jonathon Smith", AccountType.PERSONAL));
    assertEquals(3, responder.received.size());
    assertEquals(1, cache.size());
  }

  @Test
  void listenersHearEveryResultAndTheirFailuresAreIgnored() {
    List<VerificationResult> heard = new CopyOnWriteArrayList<>();
    UkCopClient c =
        client(
            b ->
                b.listener(
                        r -> {
                          throw new IllegalStateException("broken listener");
                        })
                    .listener(heard::add));
    VerificationResult r = c.verify(request("12345678", "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(List.of(r), heard);
  }

  // --- Misuse ------------------------------------------------------------------------------

  @Test
  void nonUkAccountIsRefused() {
    PayeeCheckRequest german = new PayeeCheckRequest(() -> "DE", "Jane", AccountType.PERSONAL);
    UkCopClient c = client();
    assertThrows(IllegalArgumentException.class, () -> c.verify(german));
  }

  @Test
  void headersSetByTheClientCannotBeOverridden() {
    UkCopClient.Builder b =
        UkCopClient.builder(HTTP, ParticipantDirectory.fixed(responder.participant("x")), CODEC);
    assertThrows(IllegalArgumentException.class, () -> b.header("Authorization", "Bearer x"));
    assertThrows(IllegalArgumentException.class, () -> b.header("bad name", "x"));
  }
}
