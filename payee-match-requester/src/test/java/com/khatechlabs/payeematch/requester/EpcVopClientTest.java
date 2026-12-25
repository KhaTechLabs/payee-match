package com.khatechlabs.payeematch.requester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.OptionPeriod;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopAnswer;
import com.khatechlabs.payeematch.protocol.eu.VopEndpoint;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopMatchCode;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import com.khatechlabs.payeematch.protocol.eu.VopTimestamp;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests for the EU Verification of Payee client, EpcVopClient.
 *
 * @author Navjyot Joshi
 */
class EpcVopClientTest {

  private static final HttpClient HTTP =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
  private static final Bic US = Bic.parse("BNPAFRPP");
  private static final Bic PAYEE_PSP = Bic.parse("COBADEFFXXX");
  private static final Bic NO_ENDPOINT = Bic.parse("INGBNL2A");
  private static final Iban PERSON = Iban.parse(StubVopResponder.PERSON_IBAN);
  private static final Iban COMPANY = Iban.parse(StubVopResponder.COMPANY_IBAN);
  private static final Iban ELSEWHERE = Iban.parse("NL91ABNA0417164300");
  private static final String NAME = "Jürgen Müller";

  private StubVopResponder responder;
  private EpcDirectory directory;
  private final List<EuVerificationResult> heard = new CopyOnWriteArrayList<>();
  private EpcVopClient client;

  @BeforeEach
  void start() throws Exception {
    responder = new StubVopResponder();
    directory =
        StaticEpcDirectory.of(
            List.of(
                new VopParticipant(
                    PAYEE_PSP,
                    Set.of("PSDDE-BAFIN-100005"),
                    Optional.of(responder.endpoint()),
                    Set.of("LEI")),
                new VopParticipant(
                    NO_ENDPOINT, Set.of("PSDNL-DNB-1"), Optional.empty(), Set.of())));
    client = builder().build();
  }

  private EpcVopClient.Builder builder() {
    return EpcVopClient.builder(HTTP, directory, US)
        .bicResolver(IbanBicResolver.byPrefix(Map.of("DE37040044", PAYEE_PSP)))
        .backoff(Duration.ofMillis(10))
        .listener(heard::add);
  }

  @AfterEach
  void stop() {
    client.close();
    responder.close();
  }

  private EuVerificationResult verifyName(String name) {
    return client.verify(EuPayeeCheck.name(PERSON, name));
  }

  @Test
  void matchingNameIsConfirmed() {
    EuVerificationResult r = verifyName("Jurgen Muller");

    assertTrue(r.answered());
    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
    assertEquals(CheckOutcome.MATCH, r.outcome());
    assertEquals(Optional.empty(), r.matchedName());
    assertEquals(Optional.of(PAYEE_PSP), r.payeeBic());
    assertEquals(1, r.attempts());
    assertEquals(List.of(r), heard);
  }

  @Test
  void closeMatchCarriesTheNameHeldButToStringLeavesItOut() {
    // The stub holds the name beyond basic Latin, so the PSPs need an agreement for it to be read.
    client.close();
    client = builder().characterAgreements(List.of(PAYEE_PSP)).build();
    EuVerificationResult r = verifyName("Jurgen Mueler");

    assertEquals(Optional.of(VopMatchCode.CMTC), r.code());
    assertEquals(Optional.of(NAME), r.matchedName());
    assertFalse(r.toString().contains("Müller"));
    assertTrue(r.toString().contains("matchedName=(present)"));
  }

  @Test
  void requestFollowsTheSpecification() throws Exception {
    EuVerificationResult r =
        client.verify(EuPayeeCheck.name(PERSON, NAME).withAccountInformation("Sub 42"));

    StubVopResponder.Received in = responder.received.get(0);
    assertEquals(r.requestId().toString(), in.header(VopWire.REQUEST_ID));
    assertNotNull(VopTimestamp.parse(in.header(VopWire.REQUEST_TIMESTAMP)));
    assertEquals("application/json", in.header("Content-Type"));
    JsonNode body = StubVopResponder.STRICT.readTree(in.body());
    assertEquals("Jurgen Muller", body.at("/party/name").asString(), "converted to basic Latin");
    assertEquals(PERSON.value(), body.at("/partyAccount/iban").asString());
    assertEquals("COBADEFFXXX", body.at("/partyAgent/financialInstitutionId/bicfi").asString());
    // The client was given the eight-character BIC; the wire carries the eleven-character form.
    assertEquals(
        "BNPAFRPPXXX", body.at("/requestingAgent/financialInstitutionId/bicfi").asString());
    assertEquals("Sub 42", body.at("/unstructuredRemittanceInformation/0").asString());
    assertFalse(body.at("/party").has("identification"));
  }

  @Test
  void unknownAccountIsNotPossibleButAnswered() {
    Iban other = Iban.parse("DE35370400440532013002");

    EuVerificationResult r = client.verify(EuPayeeCheck.name(other, NAME));

    assertEquals(Optional.of(VopMatchCode.NOAP), r.code());
    assertEquals(CheckOutcome.NOT_POSSIBLE, r.outcome());
    assertEquals(Optional.empty(), r.failure());
  }

  @Test
  void identifierIsCheckedWithAPspThatSupportsItsScheme() {
    EuVerificationResult r =
        client.verify(EuPayeeCheck.identifier(COMPANY, PartyIdentifier.lei(StubVopResponder.LEI)));

    assertEquals(Optional.of(VopMatchCode.MTCH), r.answer().flatMap(VopAnswer::idMatch));
    assertEquals(CheckOutcome.MATCH, r.outcome());
  }

  @Test
  void identifierInASchemeThePspDoesNotCheckIsNotSent() {
    EuVerificationResult r =
        client.verify(
            EuPayeeCheck.identifier(COMPANY, PartyIdentifier.code("TXID", "DE123456789")));

    assertEquals(Optional.of(VerificationFailure.NOT_SUPPORTED), r.failure());
    assertEquals(0, r.attempts());
    assertTrue(responder.received.isEmpty());
  }

  @Test
  void bicGivenWithTheCheckIsUsedWithoutTheResolver() {
    client.close();
    client = EpcVopClient.builder(HTTP, directory, US).build();

    EuVerificationResult r =
        client.verify(EuPayeeCheck.name(PERSON, NAME).atBic(Bic.parse("COBADEFF")));

    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
  }

  @Test
  void accountWithoutAKnownPspIsNotPossibleWithoutCallingAnyone() {
    EuVerificationResult r = client.verify(EuPayeeCheck.name(ELSEWHERE, "Jan Jansen"));

    assertEquals(Optional.of(VerificationFailure.NOT_IN_DIRECTORY), r.failure());
    assertEquals(Optional.empty(), r.payeeBic());
    assertEquals(CheckOutcome.NOT_POSSIBLE, r.outcome());
    assertTrue(responder.received.isEmpty());
  }

  @Test
  void pspWithoutAnEndpointIsNotPossible() {
    EuVerificationResult r =
        client.verify(EuPayeeCheck.name(ELSEWHERE, "Jan Jansen").atBic(NO_ENDPOINT));

    assertEquals(Optional.of(VerificationFailure.NOT_IN_DIRECTORY), r.failure());
    assertEquals(Optional.of(NO_ENDPOINT), r.payeeBic());
  }

  @Test
  void failingDirectoryIsNotPossible() {
    client.close();
    EpcDirectory broken =
        new EpcDirectory() {
          @Override
          public Optional<VopParticipant> participant(Bic bic) {
            throw new IllegalStateException("down");
          }

          @Override
          public boolean hasAuthorisation(String authorisation) {
            return false;
          }
        };
    client =
        EpcVopClient.builder(HTTP, broken, US).bicResolver(iban -> Optional.of(PAYEE_PSP)).build();

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.DIRECTORY_UNAVAILABLE), r.failure());
  }

  @Test
  void unavailablePspIsRetriedWithTheSameRequestId() {
    // Generous limits: this test is about the retry, not about how fast a loaded machine answers.
    client.close();
    client =
        builder().attemptTimeout(Duration.ofSeconds(10)).deadline(Duration.ofSeconds(15)).build();
    responder.then((ex, b) -> StubVopResponder.sendJson(ex, 503, ""));

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
    assertEquals(2, r.attempts());
    assertEquals(2, responder.received.size());
    assertEquals(
        responder.received.get(0).header(VopWire.REQUEST_ID),
        responder.received.get(1).header(VopWire.REQUEST_ID));
  }

  @Test
  void formatErrorIsRejectedWithItsCodeAndNotRetried() {
    responder.then(
        (ex, b) ->
            StubVopResponder.sendJson(
                ex, 400, "{\"code\":\"FORMAT_ERROR\",\"status\":400,\"instance\":\"/party\"}"));

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.REJECTED), r.failure());
    assertEquals(Optional.of(VopErrorCode.FORMAT_ERROR), r.errorCode());
    assertEquals(1, r.attempts());
  }

  @Test
  void refusedClientIsUnauthorized() {
    responder.then(
        (ex, b) -> StubVopResponder.sendJson(ex, 401, "{\"code\":\"CLIENT_INCONSISTENT\"}"));

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.UNAUTHORIZED), r.failure());
    assertEquals(Optional.of(VopErrorCode.CLIENT_INCONSISTENT), r.errorCode());
    assertEquals(1, r.attempts());
  }

  @Test
  void answerForAnotherRequestIdIsInvalid() {
    responder.then(
        (ex, b) -> {
          ex.getResponseHeaders().add(VopWire.REQUEST_ID, UUID.randomUUID().toString());
          StubVopResponder.sendJson(ex, 200, "{\"partyNameMatch\":\"MTCH\"}");
        });

    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), verifyName(NAME).failure());
  }

  @Test
  void identifierResultForANameCheckIsInvalid() {
    responder.then((ex, b) -> StubVopResponder.sendJson(ex, 200, "{\"partyIdMatch\":\"MTCH\"}"));

    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), verifyName(NAME).failure());
  }

  @Test
  void closeMatchWithoutANameIsInvalid() {
    responder.then((ex, b) -> StubVopResponder.sendJson(ex, 200, "{\"partyNameMatch\":\"CMTC\"}"));

    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), verifyName(NAME).failure());
  }

  @Test
  void unknownResultCodeIsInvalid() {
    responder.then((ex, b) -> StubVopResponder.sendJson(ex, 200, "{\"partyNameMatch\":\"YES\"}"));

    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), verifyName(NAME).failure());
  }

  @Test
  void oversizedAnswerIsInvalid() {
    String big = "{\"partyNameMatch\":\"MTCH\",\"x\":\"" + "a".repeat(20_000) + "\"}";
    responder.then((ex, b) -> StubVopResponder.sendJson(ex, 200, big));

    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), verifyName(NAME).failure());
  }

  @Test
  void errorBodyThatIsNotAProblemStillFails() {
    responder.then(
        (ex, b) ->
            StubVopResponder.send(ex, 400, "text/plain", "bad".getBytes(StandardCharsets.UTF_8)));

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.REJECTED), r.failure());
    assertEquals(Optional.empty(), r.errorCode());
  }

  @Test
  void slowPspTimesOutWithinTheDeadline() {
    client.close();
    client =
        builder().attemptTimeout(Duration.ofMillis(200)).deadline(Duration.ofMillis(500)).build();
    StubVopResponder.Behaviour slow =
        (ex, b) -> {
          try {
            Thread.sleep(1_500);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          StubVopResponder.answer(ex, b);
        };
    responder.then(slow);
    responder.then(slow);
    responder.then(slow);

    long start = System.nanoTime();
    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.TIMEOUT), r.failure());
    assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofMillis(1_200)) < 0);
  }

  @Test
  void aResponseThatArrivesAfterTheDeadlineIsDiscarded() throws Exception {
    // Rulebook 3.3.2: a response that comes after the requester was told the check was not possible
    // is not used.
    client.close();
    client =
        builder()
            .maxAttempts(1)
            .attemptTimeout(Duration.ofMillis(200))
            .deadline(Duration.ofMillis(300))
            .build();
    responder.then(
        (ex, b) -> {
          try {
            Thread.sleep(700);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          try {
            StubVopResponder.answer(ex, b);
          } catch (java.io.IOException e) {
            // the client has gone away, as expected
          }
        });

    EuVerificationResult r = verifyName(NAME);
    Thread.sleep(1_000);

    assertEquals(Optional.of(VerificationFailure.TIMEOUT), r.failure());
    assertEquals(CheckOutcome.NOT_POSSIBLE, r.outcome());
    assertEquals(List.of(r), heard, "one result, and the late answer changed nothing");
  }

  @Test
  void repeatedFailuresOpenTheCircuit() {
    client.close();
    client = builder().maxAttempts(1).circuitBreaker(2, Duration.ofMinutes(1)).build();
    for (int i = 0; i < 2; i++) {
      responder.then((ex, b) -> StubVopResponder.sendJson(ex, 503, ""));
      assertEquals(Optional.of(VerificationFailure.RESPONDER_ERROR), verifyName(NAME).failure());
    }

    EuVerificationResult r = verifyName(NAME);

    assertEquals(Optional.of(VerificationFailure.CIRCUIT_OPEN), r.failure());
    assertEquals(0, r.attempts());
    assertTrue(client.isCircuitOpen(PAYEE_PSP));
    assertEquals(2, responder.received.size());
  }

  @Test
  void asyncCheckGivesTheSameResult() {
    EuVerificationResult r = client.verifyAsync(EuPayeeCheck.name(PERSON, NAME)).join();

    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
  }

  @Test
  void theDirectoryAddressIsUsedAsStoredWithoutAddingAPath() {
    // EDS stores the full endpoint address; the path is not always /vop/v1/payee-verifications.
    StaticEpcDirectory prefixed =
        StaticEpcDirectory.of(
            List.of(
                new VopParticipant(
                    PAYEE_PSP,
                    Set.of("PSDDE-BAFIN-100005"),
                    Optional.of(responder.prefixedEndpoint()),
                    Set.of("LEI"))));
    EpcVopClient other =
        EpcVopClient.builder(HTTP, prefixed, US)
            .bicResolver(IbanBicResolver.byPrefix(Map.of("DE37040044", PAYEE_PSP)))
            .build();

    EuVerificationResult r = other.verify(EuPayeeCheck.name(PERSON, NAME));

    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
    assertEquals(1, responder.received.size());
  }

  private EpcVopClient clientFor(EdsEnvironment env, VopParticipant... participants) {
    return EpcVopClient.builder(HTTP, StaticEpcDirectory.of(List.of(participants)), US)
        .bicResolver(IbanBicResolver.byPrefix(Map.of("DE37040044", PAYEE_PSP)))
        .environment(env)
        .backoff(Duration.ofMillis(10))
        .build();
  }

  private VopParticipant payee(
      List<VopEndpoint> endpoints, Map<String, OptionPeriod> options, Set<VopRole> roles) {
    return new VopParticipant(
        PAYEE_PSP,
        Set.of("PSDDE-BAFIN-100005"),
        endpoints,
        options,
        roles,
        Set.of(),
        Optional.empty(),
        Optional.empty());
  }

  private VopEndpoint record(
      java.net.URI uri, EdsEnvironment env, int priority, Instant from, Optional<Instant> until) {
    return new VopEndpoint(uri, env, VopEndpoint.CURRENT_VERSION, priority, from, until);
  }

  @Test
  void anAnswerWithCharactersBeyondBasicLatinIsRefusedWithoutAnAgreement() {
    // EPC288-23 II: a message in other characters without an agreement is rejected, not used.
    EuVerificationResult r = verifyName("Jurgen Mueler");

    assertFalse(r.answered());
    assertEquals(Optional.of(VerificationFailure.INVALID_RESPONSE), r.failure());
    assertEquals(Optional.empty(), r.matchedName());

    // A PSP with an agreement with the payee's PSP may send them.
    client.close();
    client = builder().characterAgreements(List.of(PAYEE_PSP)).build();
    assertEquals(Optional.of(NAME), verifyName("Jurgen Mueler").matchedName());
  }

  @Test
  void aNameIsSentAsGivenOnlyToAPspWithACharacterAgreement() throws Exception {
    EpcVopClient agreed = builder().characterAgreements(List.of(PAYEE_PSP)).build();
    agreed.verify(EuPayeeCheck.name(PERSON, NAME));
    EpcVopClient elsewhere = builder().characterAgreements(List.of(Bic.parse("DEUTDEFF"))).build();
    elsewhere.verify(EuPayeeCheck.name(PERSON, NAME));

    assertEquals(
        NAME,
        StubVopResponder.STRICT
            .readTree(responder.received.get(0).body())
            .at("/party/name")
            .asString());
    assertEquals(
        "Jurgen Muller",
        StubVopResponder.STRICT
            .readTree(responder.received.get(1).body())
            .at("/party/name")
            .asString());
    agreed.close();
    elsewhere.close();
  }

  @Test
  void theBackupAddressIsUsedWhenThePrimaryDoesNotAnswer() {
    java.net.URI dead = java.net.URI.create("https://127.0.0.1:1/vop/v1/payee-verifications");
    // the stub speaks plain http, so the dead primary is https on a closed port
    EpcVopClient other =
        clientFor(
            EdsEnvironment.LIVE,
            payee(
                List.of(
                    record(
                        responder.endpoint(),
                        EdsEnvironment.LIVE,
                        2,
                        Instant.MIN,
                        Optional.empty()),
                    record(dead, EdsEnvironment.LIVE, 1, Instant.MIN, Optional.empty())),
                Map.of(),
                Set.of()));

    EuVerificationResult r = other.verify(EuPayeeCheck.name(PERSON, NAME));

    assertEquals(Optional.of(VopMatchCode.MTCH), r.code());
    assertEquals(2, r.attempts());
  }

  @Test
  void onlyRecordsOfTheChosenEnvironmentAndTheCurrentTimeAreUsed() {
    Instant now = Instant.now();
    VopParticipant test =
        payee(
            List.of(
                record(
                    responder.endpoint(), EdsEnvironment.TEST, 1, Instant.MIN, Optional.empty())),
            Map.of(),
            Set.of());
    assertEquals(
        VerificationFailure.NOT_IN_DIRECTORY,
        clientFor(EdsEnvironment.LIVE, test)
            .verify(EuPayeeCheck.name(PERSON, NAME))
            .failure()
            .get());
    assertEquals(
        Optional.of(VopMatchCode.MTCH),
        clientFor(EdsEnvironment.TEST, test).verify(EuPayeeCheck.name(PERSON, NAME)).code());

    VopParticipant expired =
        payee(
            List.of(
                record(
                    responder.endpoint(),
                    EdsEnvironment.LIVE,
                    1,
                    Instant.MIN,
                    Optional.of(now.minusSeconds(60)))),
            Map.of(),
            Set.of());
    VopParticipant future =
        payee(
            List.of(
                record(
                    responder.endpoint(),
                    EdsEnvironment.LIVE,
                    1,
                    now.plusSeconds(3600),
                    Optional.empty())),
            Map.of(),
            Set.of());
    for (VopParticipant p : List.of(expired, future)) {
      assertEquals(
          VerificationFailure.NOT_IN_DIRECTORY,
          clientFor(EdsEnvironment.LIVE, p)
              .verify(EuPayeeCheck.name(PERSON, NAME))
              .failure()
              .get());
    }
  }

  @Test
  void aParticipantWithoutTheRespondingRoleIsNotCalled() {
    VopParticipant requesterOnly =
        payee(List.of(VopEndpoint.live(responder.endpoint())), Map.of(), Set.of(VopRole.REQUES));
    assertEquals(
        VerificationFailure.NOT_IN_DIRECTORY,
        clientFor(EdsEnvironment.LIVE, requesterOnly)
            .verify(EuPayeeCheck.name(PERSON, NAME))
            .failure()
            .get());
  }

  @Test
  void anIdentificationCodeIsSupportedOnlyInsideItsDates() {
    LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
    VopParticipant ended =
        payee(
            List.of(VopEndpoint.live(responder.endpoint())),
            Map.of(
                "VERLEI", new OptionPeriod(today.minusDays(30), Optional.of(today.minusDays(1)))),
            Set.of());
    VopParticipant notYet =
        payee(
            List.of(VopEndpoint.live(responder.endpoint())),
            Map.of("VERLEI", OptionPeriod.from(today.plusDays(1))),
            Set.of());
    for (VopParticipant p : List.of(ended, notYet)) {
      assertEquals(
          VerificationFailure.NOT_SUPPORTED,
          clientFor(EdsEnvironment.LIVE, p)
              .verify(EuPayeeCheck.identifier(PERSON, PartyIdentifier.lei("5493001KJTIIGC8Y1R12")))
              .failure()
              .get());
    }
  }

  @Test
  void gatewayMustUseHttps() {
    assertThrows(
        IllegalArgumentException.class, () -> builder().gateway(URI.create("http://rvm.example")));
  }

  @Test
  void resolverUsesTheLongestPrefix() {
    Bic branch = Bic.parse("COBADEFF370");
    IbanBicResolver resolver =
        IbanBicResolver.byPrefix(Map.of("DE370", PAYEE_PSP, "DE 3704 0044", branch));

    assertEquals(Optional.of(branch), resolver.find(PERSON));
    assertEquals(Optional.empty(), resolver.find(ELSEWHERE));
    assertEquals(Optional.empty(), IbanBicResolver.none().find(PERSON));
    assertThrows(
        IllegalArgumentException.class, () -> IbanBicResolver.byPrefix(Map.of("DE", PAYEE_PSP)));
  }

  @Test
  void checkNeedsExactlyOneOfNameAndIdentifier() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new EuPayeeCheck(
                PERSON,
                Optional.of("A"),
                Optional.of(PartyIdentifier.lei(StubVopResponder.LEI)),
                Optional.empty(),
                Optional.empty()));
    assertThrows(IllegalArgumentException.class, () -> EuPayeeCheck.name(PERSON, " "));
    assertFalse(EuPayeeCheck.name(PERSON, NAME).toString().contains("Jürgen"));
  }
}
