package com.khatechlabs.payeematch.requester;

import static com.khatechlabs.payeematch.requester.Fixtures.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckResponse;
import com.khatechlabs.payeematch.protocol.Problem;
import com.khatechlabs.payeematch.protocol.SchemeException;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The verified-pair cache, the JSON codec, the mock client and the result type.
 *
 * @author Navjyot Joshi
 */
class SupportTest {

  private static final JacksonClientWireCodec<Fixtures.CheckRequest, Fixtures.CheckResponse> CODEC =
      JacksonClientWireCodec.of(
          new Fixtures.TestCodec(), Fixtures.CheckResponse.class, StubResponder.JSON);

  private static VerificationResult answered(CheckOutcome outcome) {
    return VerificationResult.answered(
        new PayeeCheckResponse(outcome, Optional.empty(), Optional.empty()),
        "bank-b",
        "id-1",
        1,
        Duration.ofMillis(5));
  }

  // --- Verified-pair cache -----------------------------------------------------------------

  @Test
  void cacheKeyIgnoresCaseAndSpacingButNotTheAccountOrType() {
    VerifiedPairCache cache = VerifiedPairCache.builder(new byte[32]).build();
    cache.put(
        request("12345678", "Jonathan Smith", AccountType.PERSONAL), answered(CheckOutcome.MATCH));
    assertTrue(
        cache.get(request("12345678", " jonathan\tSMITH ", AccountType.PERSONAL)).isPresent());
    assertTrue(cache.get(request("12345679", "Jonathan Smith", AccountType.PERSONAL)).isEmpty());
    assertTrue(cache.get(request("12345678", "Jonathan Smith", AccountType.BUSINESS)).isEmpty());
    assertTrue(cache.get(request("12345678", "Jonathan Smyth", AccountType.PERSONAL)).isEmpty());
  }

  @Test
  void cacheEntriesExpire() {
    Fixtures.MutableClock clock = new Fixtures.MutableClock(Instant.parse("2026-12-01T00:00:00Z"));
    VerifiedPairCache cache =
        VerifiedPairCache.builder(new byte[32]).ttl(Duration.ofMinutes(5)).clock(clock).build();
    cache.put(request("12345678", "Jane", AccountType.PERSONAL), answered(CheckOutcome.MATCH));
    clock.advance(Duration.ofMinutes(5));
    assertTrue(cache.get(request("12345678", "Jane", AccountType.PERSONAL)).isEmpty());
    assertEquals(0, cache.size());
  }

  @Test
  void cacheNeverKeepsFailures() {
    VerifiedPairCache cache =
        VerifiedPairCache.builder(new byte[32]).outcomes(EnumSet.allOf(CheckOutcome.class)).build();
    cache.put(
        request("12345678", "Jane", AccountType.PERSONAL),
        VerificationResult.failed(
            VerificationFailure.TIMEOUT,
            Optional.empty(),
            Optional.empty(),
            "id",
            2,
            Duration.ofSeconds(5)));
    cache.put(request("12345678", "Jo", AccountType.PERSONAL), answered(CheckOutcome.NO_MATCH));
    assertEquals(1, cache.size());
  }

  @Test
  void cacheKeepsOnlyTheMostRecentlyUsed() {
    VerifiedPairCache cache = VerifiedPairCache.builder(new byte[32]).maxEntries(2).build();
    cache.put(request("11111111", "A", AccountType.PERSONAL), answered(CheckOutcome.MATCH));
    cache.put(request("22222222", "B", AccountType.PERSONAL), answered(CheckOutcome.MATCH));
    cache.get(request("11111111", "A", AccountType.PERSONAL));
    cache.put(request("33333333", "C", AccountType.PERSONAL), answered(CheckOutcome.MATCH));
    assertTrue(cache.get(request("11111111", "A", AccountType.PERSONAL)).isPresent());
    assertTrue(cache.get(request("22222222", "B", AccountType.PERSONAL)).isEmpty());
  }

  @Test
  void cacheNeedsALongEnoughKey() {
    assertThrows(IllegalArgumentException.class, () -> VerifiedPairCache.builder(new byte[16]));
  }

  // --- JSON codec --------------------------------------------------------------------------

  @Test
  void codecReadsAnswers() {
    PayeeCheckResponse r =
        CODEC.decodeResponse(
            "{\"outcome\":\"CLOSE_MATCH\",\"reasonCode\":\"MBAM\",\"accountName\":\"J Smith\"}"
                .getBytes(StandardCharsets.UTF_8));
    assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
    assertEquals(Optional.of("J Smith"), r.accountName());
  }

  @Test
  void codecDoesNotQuoteAnInvalidBody() {
    SchemeException e =
        assertThrows(
            SchemeException.class,
            () -> CODEC.decodeResponse("{\"outcome\": Jonathan".getBytes(StandardCharsets.UTF_8)));
    assertTrue(
        !e.getMessage().contains("Jonathan") && !e.problem().toString().contains("Jonathan"));
  }

  @Test
  void codecKeepsOnlyTypeTitleAndStatusOfProblems() {
    Optional<Problem> p =
        CODEC.decodeProblem(
            404,
            "{\"type\":\"https://x.example/p\",\"title\":\"Not\\nfound\",\"detail\":\"secret\"}"
                .getBytes(StandardCharsets.UTF_8));
    assertEquals("Not found", p.orElseThrow().title());
    assertEquals(404, p.orElseThrow().status());
    assertEquals("https://x.example/p", p.orElseThrow().type().toString());
    assertTrue(p.orElseThrow().detail().isEmpty());
    assertTrue(CODEC.decodeProblem(500, "<html>".getBytes(StandardCharsets.UTF_8)).isEmpty());
    assertTrue(CODEC.decodeProblem(500, new byte[0]).isEmpty());
  }

  // --- Mock client -------------------------------------------------------------------------

  @Test
  void mockAnswersWithTheRealMatchingAndFixedResults() {
    UkAccount timeout = UkAccount.of(Fixtures.SORT_CODE, "44444444");
    UkAccount fixed = UkAccount.of(Fixtures.SORT_CODE, "55555555");
    MockPayeeVerificationClient mock =
        MockPayeeVerificationClient.builder()
            .responder(Fixtures.RESPONDER, Fixtures::lookup)
            .fail(timeout, VerificationFailure.TIMEOUT)
            .answer(
                fixed,
                new PayeeCheckResponse(CheckOutcome.MATCH, Optional.empty(), Optional.empty()))
            .build();

    assertEquals(
        Optional.of("MBAM"),
        mock.verify(request("12345678", "Jonathon Smith", AccountType.PERSONAL)).reasonCode());
    assertEquals(
        Optional.of(VerificationFailure.TIMEOUT),
        mock.verify(request("44444444", "Anyone", AccountType.PERSONAL)).failure());
    assertEquals(
        CheckOutcome.MATCH,
        mock.verify(request("55555555", "Anyone", AccountType.PERSONAL)).outcome());
    List<VerificationResult> batch =
        mock.verifyBatch(
            List.of(
                request("12345678", "Jonathan Smith", AccountType.PERSONAL),
                request("99999999", "Nobody", AccountType.PERSONAL)),
            4);
    assertEquals(CheckOutcome.MATCH, batch.get(0).outcome());
    assertEquals(Optional.of("AC01"), batch.get(1).reasonCode());
  }

  @Test
  void mockWithoutResponderHasNoParticipant() {
    VerificationResult r =
        MockPayeeVerificationClient.builder()
            .build()
            .verify(request("12345678", "Jane", AccountType.PERSONAL));
    assertEquals(Optional.of(VerificationFailure.NOT_IN_DIRECTORY), r.failure());
  }

  // --- Result ------------------------------------------------------------------------------

  @Test
  void failedResultMustBeNotPossible() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new VerificationResult(
                CheckOutcome.MATCH,
                Optional.empty(),
                Optional.empty(),
                Optional.of(VerificationFailure.TIMEOUT),
                Optional.empty(),
                Optional.empty(),
                "id",
                1,
                Duration.ZERO,
                false));
  }
}
