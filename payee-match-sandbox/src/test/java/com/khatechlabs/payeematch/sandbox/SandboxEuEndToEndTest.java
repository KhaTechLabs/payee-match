package com.khatechlabs.payeematch.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.requester.EpcVopClient;
import com.khatechlabs.payeematch.requester.EuPayeeCheck;
import com.khatechlabs.payeematch.requester.EuVerificationResult;
import com.khatechlabs.payeematch.requester.VerificationFailure;
import com.khatechlabs.payeematch.responder.CheckRecord;
import java.io.StringReader;
import java.io.StringWriter;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The real EU requester client against the sandbox over mutual TLS: every EU scenario account and
 * every standard fault.
 *
 * @author Navjyot Joshi
 */
class SandboxEuEndToEndTest {

  @RegisterExtension
  static final PayeeMatchSandboxExtension SANDBOX = new PayeeMatchSandboxExtension();

  private static EpcVopClient fast;

  @BeforeAll
  static void client() {
    fast =
        SANDBOX
            .sandbox()
            .euClientBuilder()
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

  private static EuVerificationResult name(Iban iban, String name) {
    return fast.verify(EuPayeeCheck.name(iban, name));
  }

  private static Optional<VopMatchCode> code(Iban iban, String name) {
    EuVerificationResult r = name(iban, name);
    assertTrue(r.answered(), r.toString());
    return r.code();
  }

  // --- Scenario accounts -----------------------------------------------------------------------

  @Test
  void personalAccount(EpcVopClient client) {
    EuVerificationResult r =
        client.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Juergen Mueller"));
    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
    assertEquals(Optional.of(SandboxEuScenarios.BIC), r.payeeBic());
  }

  @Test
  void closeMatchReturnsTheNameInBasicLatin() {
    EuVerificationResult r = name(SandboxEuScenarios.PERSONAL, "Jurgen Mueler");
    assertEquals(Optional.of(VopMatchCode.CMTC), r.code());
    assertEquals(Optional.of("Jurgen Muller"), r.matchedName());
  }

  @Test
  void otherNameDoesNotMatch() {
    assertEquals(
        Optional.of(VopMatchCode.NMTC), code(SandboxEuScenarios.PERSONAL, "Hans Zimmermann"));
  }

  @Test
  void jointAccountMatchesEitherHolder() {
    assertEquals(Optional.of(VopMatchCode.MTCH), code(SandboxEuScenarios.JOINT, "Marie Dupont"));
    assertEquals(Optional.of(VopMatchCode.MTCH), code(SandboxEuScenarios.JOINT, "Pierre Dupont"));
  }

  @Test
  void businessMatchesWithoutItsLegalForm() {
    assertEquals(Optional.of(VopMatchCode.MTCH), code(SandboxEuScenarios.BUSINESS, "Acme Handels"));
  }

  @Test
  void tradingNameMatches() {
    assertEquals(
        Optional.of(VopMatchCode.MTCH), code(SandboxEuScenarios.TRADING_AS, "Pasticceria Rossi"));
  }

  @Test
  void greekNameIsReadInLatinLetters() {
    Optional<VopMatchCode> c = code(SandboxEuScenarios.GREEK, "Georgios Papadopoulos");
    assertEquals(Optional.of(VopMatchCode.MTCH), c);
  }

  @Test
  void closedAndUnknownAccountsAreNotApplicable() {
    assertEquals(Optional.of(VopMatchCode.NOAP), code(SandboxEuScenarios.CLOSED, "Lukas Schmidt"));
    assertEquals(Optional.of(VopMatchCode.NOAP), code(SandboxEuScenarios.UNKNOWN, "Lukas Schmidt"));
  }

  @Test
  void identificationCodesAreChecked() {
    assertEquals(
        Optional.of(VopMatchCode.MTCH),
        fast.verify(EuPayeeCheck.identifier(SandboxEuScenarios.BUSINESS, SandboxEuScenarios.LEI))
            .code());
    assertEquals(
        Optional.of(VopMatchCode.MTCH),
        fast.verify(
                EuPayeeCheck.identifier(
                    SandboxEuScenarios.BUSINESS, PartyIdentifier.code("TXID", "de 123 456 789")))
            .code());
    assertEquals(
        Optional.of(VopMatchCode.NMTC),
        fast.verify(
                EuPayeeCheck.identifier(
                    SandboxEuScenarios.BUSINESS, PartyIdentifier.code("TXID", "DE999999999")))
            .code());
    assertEquals(
        Optional.of(VerificationFailure.NOT_SUPPORTED),
        fast.verify(
                EuPayeeCheck.identifier(
                    SandboxEuScenarios.BUSINESS, PartyIdentifier.code("CUST", "42")))
            .failure());
  }

  @Test
  void pspOutsideTheSchemeIsNotCalled(PayeeMatchSandbox sandbox) {
    EuVerificationResult r = name(SandboxEuScenarios.NOT_IN_SCHEME, "Lukas Schmidt");
    assertEquals(Optional.of(VerificationFailure.NOT_IN_DIRECTORY), r.failure());
    assertEquals(Optional.of(SandboxEuScenarios.NOT_IN_SCHEME_BIC), r.payeeBic());
    assertEquals(0, sandbox.requestCount());
  }

  // --- Faults ----------------------------------------------------------------------------------

  @Test
  void standardFaults() {
    assertEquals(Optional.of(VerificationFailure.TIMEOUT), fault(SandboxEuScenarios.FAULT_TIMEOUT));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        fault(SandboxEuScenarios.FAULT_SERVER_ERROR));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        fault(SandboxEuScenarios.FAULT_UNAVAILABLE));
    assertEquals(
        Optional.of(VerificationFailure.RATE_LIMITED),
        fault(SandboxEuScenarios.FAULT_RATE_LIMITED));
    assertEquals(
        Optional.of(VerificationFailure.INVALID_RESPONSE),
        fault(SandboxEuScenarios.FAULT_MALFORMED));
    assertEquals(
        Optional.of(VerificationFailure.CONNECTION_FAILED),
        fault(SandboxEuScenarios.FAULT_CONNECTION_CLOSED));
  }

  private static Optional<VerificationFailure> fault(Iban iban) {
    return name(iban, "Fault Account").failure();
  }

  @Test
  void slowAccountAnswersAfterASecond(EpcVopClient client) {
    EuVerificationResult r =
        client.verify(EuPayeeCheck.name(SandboxEuScenarios.FAULT_SLOW, "Anna Becker"));
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertTrue(r.elapsed().compareTo(Duration.ofMillis(900)) >= 0, r.elapsed().toString());
  }

  @Test
  void faultSetDuringATestIsClearedAfterIt(PayeeMatchSandbox sandbox) {
    sandbox.fault(SandboxEuScenarios.PERSONAL, Fault.status(503));
    assertEquals(
        Optional.of(VerificationFailure.RESPONDER_ERROR),
        name(SandboxEuScenarios.PERSONAL, "Jürgen Müller").failure());
  }

  @Test
  void recordsChecksWithTheRequestingBicAndNoNames(PayeeMatchSandbox sandbox) {
    name(SandboxEuScenarios.PERSONAL, "Jürgen Müller");
    List<CheckRecord> records = sandbox.checks();
    assertEquals(1, records.size(), "faults set by other tests must be gone: " + records);
    CheckRecord r = records.get(0);
    assertEquals(Optional.of(SandboxEuScenarios.REQUESTER_BIC.value()), r.clientId());
    assertEquals(Optional.of(CheckOutcome.MATCH), r.outcome());
    assertFalse(r.toString().contains("Jürgen"));
  }

  // --- Security --------------------------------------------------------------------------------

  @Test
  void requesterNotInTheDirectoryIsRefused(PayeeMatchSandbox sandbox) {
    Bic stranger = Bic.parse("SBXXDEF0XXX");
    EpcDirectory withStranger =
        StaticEpcDirectory.of(
            List.of(
                new VopParticipant(
                    SandboxEuScenarios.BIC,
                    Set.of(),
                    Optional.of(sandbox.euCheckUri()),
                    Set.of("LEI"))));
    try (EpcVopClient client =
        EpcVopClient.builder(sandbox.httpClient(), withStranger, stranger)
            .bicResolver(sandbox.euBicResolver())
            .build()) {
      EuVerificationResult r =
          client.verify(EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jürgen Müller"));
      assertEquals(Optional.of(VerificationFailure.UNAUTHORIZED), r.failure());
      assertEquals(Optional.of(VopErrorCode.CLIENT_INCONSISTENT), r.errorCode());
    }
  }

  // --- Accounts --------------------------------------------------------------------------------

  @Test
  void standardAccountsSurviveCsv() throws Exception {
    SandboxEuAccounts standard = SandboxEuAccounts.standard();
    StringWriter w = new StringWriter();
    standard.writeCsv(w);
    SandboxEuAccounts read = SandboxEuAccounts.fromCsv(new StringReader(w.toString()));
    assertEquals(standard.all(), read.all());
    assertTrue(standard.size() > 120, "size " + standard.size());
    assertEquals(
        List.of(SandboxEuScenarios.LEI, SandboxEuScenarios.TAX_ID),
        read.find(SandboxEuScenarios.BUSINESS).orElseThrow().identifiers());
  }

  @Test
  void scenarioIbansStayAsDocumented() {
    assertEquals("DE44000000010000000001", SandboxEuScenarios.PERSONAL.value());
    assertEquals("DE33000000010000000005", SandboxEuScenarios.GREEK.value());
    assertEquals("DE33000000090000000001", SandboxEuScenarios.NOT_IN_SCHEME.value());
    assertEquals("DE34000000010000009008", SandboxEuScenarios.FAULT_SLOW.value());
  }

  @Test
  void standardAccountsAreTheSameOnEveryRun() {
    assertEquals(SandboxEuAccounts.standard().all(), SandboxEuAccounts.standard().all());
  }
}
