package com.khatechlabs.payeematch.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.requester.UkCopClient;
import com.khatechlabs.payeematch.requester.VerificationFailure;
import com.khatechlabs.payeematch.requester.VerificationResult;
import com.khatechlabs.payeematch.responder.CheckRecord;
import com.khatechlabs.payeematch.security.tls.TlsContextBuilder;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The real requester client against the sandbox over mutual TLS, with access tokens and signed
 * messages: every scenario account and every standard fault.
 *
 * @author Navjyot Joshi
 */
class SandboxEndToEndTest {

  @RegisterExtension
  static final PayeeMatchSandboxExtension SANDBOX = new PayeeMatchSandboxExtension();

  private static UkCopClient fast;

  @BeforeAll
  static void client() {
    fast =
        SANDBOX
            .sandbox()
            .clientBuilder(SandboxFormat.clientCodec())
            .attemptTimeout(Duration.ofSeconds(2))
            .deadline(Duration.ofSeconds(4))
            .backoff(Duration.ZERO)
            .circuitBreaker(1_000, Duration.ofSeconds(1))
            .build();
  }

  @AfterAll
  static void close() {
    fast.close();
  }

  private static VerificationResult check(UkAccount account, String name, AccountType type) {
    return fast.verify(new PayeeCheckRequest(account, name, type));
  }

  // --- Scenario accounts -----------------------------------------------------------------------

  @Test
  void personalAccount(UkCopClient client) {
    VerificationResult r =
        client.verify(
            new PayeeCheckRequest(
                SandboxScenarios.PERSONAL, "Jonathan Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome(), r + " " + r.problem());
    assertTrue(r.answered());
  }

  @Test
  void closeMatchReturnsTheName() {
    VerificationResult r = check(SandboxScenarios.PERSONAL, "Jonathon Smith", AccountType.PERSONAL);
    assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
    assertEquals(Optional.of("MBAM"), r.reasonCode());
    assertEquals(Optional.of("Jonathan Smith"), r.accountName());
  }

  @Test
  void wrongAccountType() {
    VerificationResult r = check(SandboxScenarios.PERSONAL, "Jonathan Smith", AccountType.BUSINESS);
    assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
    assertEquals(Optional.of("PANM"), r.reasonCode());
  }

  @Test
  void otherNameDoesNotMatch() {
    VerificationResult r = check(SandboxScenarios.PERSONAL, "Peter Jackson", AccountType.PERSONAL);
    assertEquals(CheckOutcome.NO_MATCH, r.outcome());
    assertEquals(Optional.of("ANNM"), r.reasonCode());
  }

  @Test
  void businessAccountMatchesAnotherLegalFormSpelling() {
    VerificationResult r =
        check(SandboxScenarios.BUSINESS, "Acme Trading Limited", AccountType.BUSINESS);
    assertEquals(CheckOutcome.MATCH, r.outcome());
  }

  @Test
  void tradingNameIsACloseMatchAndCharityMatches() {
    assertEquals(
        CheckOutcome.MATCH,
        check(SandboxScenarios.TRADING_AS, "Priya Patel", AccountType.BUSINESS).outcome());
    VerificationResult tradingName =
        check(SandboxScenarios.TRADING_AS, "Patel Plumbing", AccountType.BUSINESS);
    assertEquals(CheckOutcome.CLOSE_MATCH, tradingName.outcome());
    assertEquals(Optional.of("MBAM"), tradingName.reasonCode());
    assertEquals(
        CheckOutcome.MATCH,
        check(SandboxScenarios.CHARITY, "Harbour Community Trust", AccountType.BUSINESS).outcome());
  }

  @Test
  void jointAccountMatchesBothHolders() {
    assertEquals(
        CheckOutcome.MATCH,
        check(SandboxScenarios.JOINT, "Sarah Jones", AccountType.PERSONAL).outcome());
    assertEquals(
        CheckOutcome.MATCH,
        check(SandboxScenarios.JOINT, "Sarah Jones and David Jones", AccountType.PERSONAL)
            .outcome());
  }

  @Test
  void statusAccountsGiveTheirReasonCodes() {
    assertEquals(Optional.of("OPTO"), reason(SandboxScenarios.OPTED_OUT, "Jane Doe"));
    assertEquals(Optional.of("AC01"), reason(SandboxScenarios.CLOSED, "Robert Brown"));
    assertEquals(Optional.of("CASS"), reason(SandboxScenarios.SWITCHED, "Emily Clark"));
    assertEquals(
        Optional.of("ACNS"), reason(SandboxScenarios.NOT_SUPPORTED, "Northern Savings Pool"));
    assertEquals(Optional.of("AC01"), reason(SandboxScenarios.UNKNOWN, "Anyone"));
    assertEquals(
        Optional.of("SCNS"),
        reason(new UkAccount(SandboxScenarios.NOT_SERVED, "12345678", Optional.empty()), "Anyone"));
  }

  @Test
  void rollNumberMustMatch() {
    assertEquals(
        CheckOutcome.MATCH,
        check(SandboxScenarios.ROLL_NUMBER, "Michael Green", AccountType.PERSONAL).outcome());
    UkAccount withoutRoll =
        new UkAccount(
            SandboxScenarios.BUILDING_SOCIETY,
            SandboxScenarios.ROLL_NUMBER.accountNumber(),
            Optional.empty());
    UkAccount wrongRoll =
        new UkAccount(
            SandboxScenarios.BUILDING_SOCIETY,
            SandboxScenarios.ROLL_NUMBER.accountNumber(),
            Optional.of("XYZ/999999"));
    assertEquals(Optional.of("IVCR"), reason(withoutRoll, "Michael Green"));
    assertEquals(Optional.of("IVCR"), reason(wrongRoll, "Michael Green"));
  }

  private static Optional<String> reason(UkAccount account, String name) {
    VerificationResult r = check(account, name, AccountType.PERSONAL);
    assertTrue(r.answered(), r.toString());
    return r.reasonCode();
  }

  // --- Faults ----------------------------------------------------------------------------------

  @Test
  void standardFaults() {
    assertEquals(Optional.of(VerificationFailure.TIMEOUT), fault(SandboxScenarios.FAULT_TIMEOUT));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        fault(SandboxScenarios.FAULT_SERVER_ERROR));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        fault(SandboxScenarios.FAULT_UNAVAILABLE));
    assertEquals(
        Optional.of(VerificationFailure.RATE_LIMITED), fault(SandboxScenarios.FAULT_RATE_LIMITED));
    assertEquals(
        Optional.of(VerificationFailure.INVALID_RESPONSE), fault(SandboxScenarios.FAULT_MALFORMED));
    assertEquals(
        Optional.of(VerificationFailure.INVALID_SIGNATURE),
        fault(SandboxScenarios.FAULT_BAD_SIGNATURE));
    assertEquals(
        Optional.of(VerificationFailure.CONNECTION_FAILED),
        fault(SandboxScenarios.FAULT_CONNECTION_CLOSED));
  }

  private static Optional<VerificationFailure> fault(UkAccount account) {
    return check(account, "Fault Account", AccountType.PERSONAL).failure();
  }

  @Test
  void slowAccountAnswersAfterASecond() {
    VerificationResult r =
        SANDBOX
            .client()
            .verify(
                new PayeeCheckRequest(
                    SandboxScenarios.FAULT_SLOW, "Oliver Taylor", AccountType.PERSONAL));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertTrue(r.elapsed().compareTo(Duration.ofMillis(900)) >= 0, r.elapsed().toString());
  }

  @Test
  void faultSetDuringATestIsClearedAfterIt(PayeeMatchSandbox sandbox) {
    sandbox.fault(SandboxScenarios.PERSONAL, Fault.status(503));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        check(SandboxScenarios.PERSONAL, "Jonathan Smith", AccountType.PERSONAL).failure());
  }

  @Test
  void recordsChecksWithTheRequesterIdAndNoNames(PayeeMatchSandbox sandbox) {
    check(SandboxScenarios.PERSONAL, "Jonathan Smith", AccountType.PERSONAL);
    List<CheckRecord> records = sandbox.checks();
    assertEquals(1, records.size(), "faults set by other tests must be gone: " + records);
    CheckRecord r = records.get(0);
    assertEquals(Optional.of(SandboxPki.CLIENT_ID), r.clientId());
    assertEquals(200, r.status());
    assertEquals(Optional.of(CheckOutcome.MATCH), r.outcome());
    assertFalse(r.toString().contains("Jonathan"));
  }

  // --- Security --------------------------------------------------------------------------------

  @Test
  void connectionWithoutClientCertificateIsRefused(PayeeMatchSandbox sandbox) throws Exception {
    TlsSetup trustOnly = TlsContextBuilder.create().trustStore(trustStore(sandbox)).build();
    HttpClient http =
        HttpClient.newBuilder()
            .sslContext(trustOnly.context())
            .sslParameters(trustOnly.parameters())
            .build();
    HttpRequest req =
        HttpRequest.newBuilder(sandbox.checkUri())
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();
    assertThrows(IOException.class, () -> http.send(req, HttpResponse.BodyHandlers.ofString()));
  }

  @Test
  void requestWithoutTokenIsUnauthorized(PayeeMatchSandbox sandbox) throws Exception {
    HttpResponse<String> r = post(sandbox, body(), null);
    assertEquals(401, r.statusCode());
  }

  @Test
  void tokenRequestWithForgedAssertionIsRefused(PayeeMatchSandbox sandbox) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(sandbox.tokenUri())
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "grant_type=client_credentials&client_assertion_type="
                        + "urn%3Aietf%3Aparams%3Aoauth%3Aclient-assertion-type%3Ajwt-bearer"
                        + "&client_assertion=eyJhbGciOiJFUzI1NiJ9.e30.AAAA"))
            .build();
    HttpResponse<String> r = sandbox.httpClient().send(req, HttpResponse.BodyHandlers.ofString());
    assertEquals(401, r.statusCode());
    assertTrue(r.body().contains("invalid_client"));
  }

  @Test
  void unsignedRequestIsRefused(PayeeMatchSandbox sandbox) throws Exception {
    String token = sandbox.tokenProvider(sandbox.httpClient()).token().authorizationHeader();
    HttpResponse<String> r = post(sandbox, body(), token);
    assertEquals(400, r.statusCode());
    assertTrue(r.body().contains("Invalid signature"), r.body());
  }

  private static String body() {
    return "{\"sortCode\":\"112233\",\"accountNumber\":\"10000001\",\"name\":\"Jonathan Smith\"}";
  }

  private static HttpResponse<String> post(PayeeMatchSandbox sandbox, String body, String auth)
      throws Exception {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(sandbox.checkUri())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (auth != null) {
      b.header("Authorization", auth);
    }
    return sandbox.httpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static java.security.KeyStore trustStore(PayeeMatchSandbox sandbox) throws Exception {
    java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
    ks.load(null, null);
    ks.setCertificateEntry("ca", sandbox.pki().caCertificate());
    return ks;
  }
}
