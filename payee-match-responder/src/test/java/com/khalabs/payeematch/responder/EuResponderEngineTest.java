package com.khalabs.payeematch.responder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khalabs.payeematch.core.AccountType;
import com.khalabs.payeematch.core.MatchConfig;
import com.khalabs.payeematch.core.PayeeMatcher;
import com.khalabs.payeematch.core.RulePack;
import com.khalabs.payeematch.protocol.CheckOutcome;
import com.khalabs.payeematch.protocol.RegisteredAccount;
import com.khalabs.payeematch.protocol.eu.Bic;
import com.khalabs.payeematch.protocol.eu.EpcVopResponder;
import com.khalabs.payeematch.protocol.eu.Iban;
import com.khalabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khalabs.payeematch.protocol.eu.VopAccountLookup;
import com.khalabs.payeematch.protocol.eu.VopParticipant;
import com.khalabs.payeematch.protocol.eu.VopTimestamp;
import com.khalabs.payeematch.protocol.eu.VopWire;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The EU responder engine end to end, from raw request to raw answer.
 *
 * @author Navjyot Joshi
 */
class EuResponderEngineTest {

  private static final Instant NOW = Instant.parse("2026-12-16T10:00:00.5Z");
  private static final String ID = "123e4567-e89b-12d3-a456-426614174000";
  private static final String TIME = "2026-12-16T09:59:59.9Z";
  private static final String HELD = "DE89370400440532013000";
  private static final String SLOW = "DE02120300000000202051";
  private static final String BROKEN = "DE02100500000054540402";
  private static final Bic US = new Bic("COBADEFFXXX");
  private static final Bic REQUESTER = new Bic("BNPAFRPPXXX");

  private static X509Certificate requesterCert;
  private static X509Certificate strangerCert;
  private static ExecutorService executor;
  private static EuResponderEngine engine;
  private static final List<CheckRecord> RECORDS = new CopyOnWriteArrayList<>();

  @BeforeAll
  static void setUp() throws Exception {
    requesterCert = Psd2TestCertificates.create("PSDFR-ACPR-30004", true);
    strangerCert = Psd2TestCertificates.create("PSDIT-BDI-99999", true);
    PayeeMatcher matcher =
        PayeeMatcher.builder()
            .rulePack(RulePack.classpath("eu"))
            .config(MatchConfig.epcRecommendations())
            .build();
    StaticEpcDirectory directory =
        StaticEpcDirectory.of(
            List.of(
                new VopParticipant(
                    REQUESTER, Set.of("PSDFR-ACPR-30004"), Optional.empty(), Set.of()),
                new VopParticipant(
                    US, Set.of("PSDDE-BAFIN-100005"), Optional.empty(), Set.of("LEI"))));
    EuAccountDirectory accounts =
        (iban, info) -> {
          switch (iban.value()) {
            case HELD -> {
              return VopAccountLookup.found(
                  RegisteredAccount.of("Jürgen Müller", AccountType.PERSONAL));
            }
            case SLOW -> {
              try {
                Thread.sleep(2_000);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              return VopAccountLookup.notFound();
            }
            case BROKEN -> throw new IllegalStateException("ledger down");
            default -> {
              return VopAccountLookup.notFound();
            }
          }
        };
    executor = Executors.newFixedThreadPool(2);
    engine =
        EuResponderEngine.builder(
                new EpcVopResponder(matcher, Set.of("LEI"), Set.of()),
                accounts,
                new EpcClientCheck(directory, true))
            .ownBics(Set.of(US))
            .lookupExecutor(executor, Duration.ofMillis(300))
            .pseudonymiser(new AccountPseudonymiser(new byte[32]))
            .listeners(List.of(RECORDS::add))
            .clock(Clock.fixed(NOW, ZoneOffset.UTC))
            .build();
  }

  @AfterAll
  static void tearDown() {
    executor.shutdownNow();
  }

  private static String nameBody(String name, String iban) {
    return "{\"party\":{\"name\":\""
        + name
        + "\"},\"partyAccount\":{\"iban\":\""
        + iban
        + "\"},\"partyAgent\":{\"financialInstitutionId\":{\"bicfi\":\"COBADEFFXXX\"}},"
        + "\"requestingAgent\":{\"financialInstitutionId\":{\"bicfi\":\"BNPAFRPPXXX\"}}}";
  }

  private static ResponderEngine.Outbound send(String body, X509Certificate cert) {
    return send(body, ID, TIME, cert);
  }

  private static ResponderEngine.Outbound send(
      String body, String id, String time, X509Certificate cert) {
    return engine.handle(
        EuResponderEngine.Inbound.of(body.getBytes(StandardCharsets.UTF_8), id, time, cert));
  }

  private static String text(ResponderEngine.Outbound out) {
    return new String(out.body(), StandardCharsets.UTF_8);
  }

  private static void assertProblem(ResponderEngine.Outbound out, int status, String code) {
    assertEquals(status, out.status(), text(out));
    assertEquals(VopWire.PROBLEM_JSON, out.contentType());
    assertTrue(text(out).contains("\"code\":\"" + code + "\""), text(out));
    assertEquals("2026-12-16T10:00:00.5Z", out.headers().get(VopWire.RESPONSE_TIMESTAMP));
  }

  @Test
  void anUnknownRequesterWithAnUnknownCertificateIsInvalid() {
    // API specification 4.4.2: neither the BIC nor the number is in the directory.
    String body = nameBody("Jurgen Muller", HELD).replace("BNPAFRPPXXX", "UNKNFRPPXXX");
    assertProblem(send(body, strangerCert), 401, "CLIENT_INVALID");
  }

  @Test
  void remittanceInformationHasOneEntryOfAtMost140Characters() {
    String base = nameBody("Jurgen Muller", HELD);
    String head = base.substring(0, base.length() - 1) + ",\"unstructuredRemittanceInformation\":";
    assertEquals(200, send(head + "[\"Invoice 42\"]}", requesterCert).status());
    assertProblem(send(head + "[\"a\",\"b\"]}", requesterCert), 400, "FORMAT_ERROR");
    assertProblem(
        send(head + "[\"" + "x".repeat(141) + "\"]}", requesterCert), 400, "FORMAT_ERROR");
    assertEquals(200, send(head + "[\"" + "x".repeat(140) + "\"]}", requesterCert).status());
  }

  @Test
  void theResponseEchoesTheRequestIdAndCarriesAMillisecondTimestamp() {
    ResponderEngine.Outbound out = send(nameBody("Jurgen Muller", HELD), requesterCert);
    assertEquals("application/json", out.contentType());
    assertEquals(ID, out.headers().get(VopWire.REQUEST_ID));
    // ISO 8601 UTC, milliseconds without trailing zeros (API specification 4.2.9)
    assertTrue(
        out.headers()
            .get(VopWire.RESPONSE_TIMESTAMP)
            .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(\\.\\d*[1-9])?Z"));
    // every error body is problem+json with the response headers too
    ResponderEngine.Outbound err = send("{\"party\":", requesterCert);
    assertEquals(VopWire.PROBLEM_JSON, err.contentType());
    assertTrue(err.headers().containsKey(VopWire.RESPONSE_TIMESTAMP));
  }

  @Test
  void aNameOutsideBasicLatinIsRefusedBeforeTheLookup() {
    ResponderEngine.Outbound refused = send(nameBody("Jürgen Müller", HELD), requesterCert);
    assertEquals(400, refused.status());
    assertTrue(text(refused).contains("FORMAT_ERROR"));
    assertTrue(text(refused).contains("/party/name"));
    // A request that is not from a participant gets the certificate error, not this one: the
    // agreement list is read only for a requester whose certificate and BIC have been checked.
    assertProblem(send(nameBody("Jürgen Müller", HELD), strangerCert), 401, "CLIENT_INCONSISTENT");
  }

  @Test
  void answersANameCheck() {
    ResponderEngine.Outbound match = send(nameBody("Juergen Mueller", HELD), requesterCert);
    assertEquals(200, match.status(), text(match));
    assertEquals(EuResponderEngine.JSON, match.contentType());
    assertEquals("{\"partyNameMatch\":\"MTCH\"}", text(match));
    assertEquals(
        Map.of(VopWire.REQUEST_ID, ID, VopWire.RESPONSE_TIMESTAMP, "2026-12-16T10:00:00.5Z"),
        match.headers());

    ResponderEngine.Outbound close = send(nameBody("J. Muller", HELD), requesterCert);
    assertEquals("{\"partyNameMatch\":\"CMTC\",\"matchedName\":\"Jurgen Muller\"}", text(close));

    ResponderEngine.Outbound unknown =
        send(nameBody("Jurgen Muller", "NL91ABNA0417164300"), requesterCert);
    assertEquals("{\"partyNameMatch\":\"NOAP\"}", text(unknown));
  }

  @Test
  void answersAnIdentificationCheck() {
    String body =
        "{\"party\":{\"identification\":{\"organisationId\":{\"lei\":\"5299009N8OZ9BFHT6V31\"}}},"
            + "\"partyAccount\":{\"iban\":\""
            + HELD
            + "\"},\"partyAgent\":{\"financialInstitutionId\":{\"bicfi\":\"COBADEFFXXX\"}},"
            + "\"requestingAgent\":{\"financialInstitutionId\":{\"bicfi\":\"BNPAFRPPXXX\"}}}";
    assertEquals("{\"partyIdMatch\":\"NOAP\"}", text(send(body, requesterCert)));
    assertProblem(
        send(
            body.replace("\"lei\":\"5299009N8OZ9BFHT6V31\"", "\"anyBIC\":\"ACMEDEFFXXX\""),
            requesterCert),
        400,
        "FORMAT_ERROR");
  }

  @Test
  void aSlowOrFailingLedgerIsVerificationNotPossible() {
    long start = System.nanoTime();
    assertEquals(
        "{\"partyNameMatch\":\"NOAP\"}",
        text(send(nameBody("Jurgen Muller", SLOW), requesterCert)));
    assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 1_500);
    assertEquals(
        "{\"partyNameMatch\":\"NOAP\"}",
        text(send(nameBody("Jurgen Muller", BROKEN), requesterCert)));
  }

  @Test
  void refusesRequestersTheDirectoryDoesNotVouchFor() {
    assertProblem(send(nameBody("Jurgen Muller", HELD), null), 401, "CLIENT_INVALID");
    assertProblem(send(nameBody("Jurgen Muller", HELD), strangerCert), 401, "CLIENT_INCONSISTENT");
  }

  @Test
  void rejectsMalformedRequests() {
    assertProblem(send("{\"party\":", requesterCert), 400, "FORMAT_ERROR");
    ResponderEngine.Outbound unknownField =
        send(
            nameBody("Jurgen Muller", HELD).replace("\"party\":{", "\"party\":{\"x\":1,"),
            requesterCert);
    assertProblem(unknownField, 400, "FORMAT_ERROR");
    assertFalse(text(unknownField).contains("Müller"), "the body is not echoed");
    assertProblem(
        send(nameBody("Jurgen Muller", HELD), "nope", TIME, requesterCert), 400, "FORMAT_ERROR");
    assertProblem(
        send(nameBody("Jurgen Muller", HELD).replace("COBADEFFXXX", "DEUTDEFFXXX"), requesterCert),
        400,
        "FORMAT_ERROR");
    assertProblem(send("x".repeat(20_000), requesterCert), 400, "FORMAT_ERROR");
  }

  @Test
  void rejectsStaleOrFutureTimestamps() {
    String old = VopTimestamp.format(NOW.minusSeconds(120));
    String future = VopTimestamp.format(NOW.plusSeconds(60));
    assertProblem(
        send(nameBody("Jurgen Muller", HELD), ID, old, requesterCert), 400, "TIMESTAMP_INVALID");
    assertProblem(
        send(nameBody("Jurgen Muller", HELD), ID, future, requesterCert), 400, "TIMESTAMP_INVALID");
    assertProblem(
        send(nameBody("Jurgen Muller", HELD), ID, "2026-12-16T09:59:59.900Z", requesterCert),
        400,
        "TIMESTAMP_INVALID");
  }

  @Test
  void recordsEachCheckWithoutPersonalData() {
    RECORDS.clear();
    send(nameBody("J. Muller", HELD), requesterCert);
    send(nameBody("Jurgen Muller", HELD), strangerCert);
    assertEquals(2, RECORDS.size());
    CheckRecord ok = RECORDS.get(0);
    assertEquals(Optional.of("BNPAFRPPXXX"), ok.clientId());
    assertEquals(Optional.of(CheckOutcome.CLOSE_MATCH), ok.outcome());
    assertEquals(Optional.of("CMTC"), ok.reasonCode());
    assertEquals(22, ok.accountReference().orElseThrow().length());
    assertFalse(ok.accountReference().get().contains(new Iban(HELD).bban()));
    CheckRecord refused = RECORDS.get(1);
    assertEquals(401, refused.status());
    assertEquals(Optional.of("CLIENT_INCONSISTENT"), refused.problem());
  }
}
