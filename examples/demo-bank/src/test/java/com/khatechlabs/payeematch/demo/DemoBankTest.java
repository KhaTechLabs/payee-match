package com.khatechlabs.payeematch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.khatechlabs.payeematch.demo.eu.EuLedger;
import com.khatechlabs.payeematch.demo.ledger.Ledger;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcVopCodec;
import com.khatechlabs.payeematch.protocol.eu.Iban;
import com.khatechlabs.payeematch.protocol.eu.PartyIdentifier;
import com.khatechlabs.payeematch.protocol.eu.VopCheck;
import com.khatechlabs.payeematch.protocol.eu.VopWire;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.sandbox.PayeeMatchSandbox;
import com.khatechlabs.payeematch.sandbox.SandboxEuScenarios;
import com.khatechlabs.payeematch.sandbox.SandboxScenarios;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Demo Bank end to end: other institutions checking names against its ledger through the responder,
 * and its payment screen checking payees held by the sandbox through the requester, over mutual TLS
 * with tokens and signatures, set up only from the files the sandbox writes.
 *
 * @author Navjyot Joshi
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DemoBankTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Demo Bank's own answer-signing key, and a requester that checks names with Demo Bank. */
  private static final KeyPair DEMO_KEYS;

  private static final KeyPair REQUESTER_KEYS;
  private static PayeeMatchSandbox sandbox;

  /** The sandbox requester's certificate, Base64 DER, as a gateway would forward it. */
  private static String requesterCertificate;

  static {
    try {
      DEMO_KEYS = ecKeys();
      REQUESTER_KEYS = ecKeys();
    } catch (GeneralSecurityException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @DynamicPropertySource
  static void setUp(DynamicPropertyRegistry registry) throws Exception {
    sandbox = PayeeMatchSandbox.builder().start();
    Path dir = Files.createTempDirectory("demo-bank-sandbox");
    sandbox.writeTo(dir);
    Path demoKey =
        write(dir.resolve("demo-signing.pem"), "PRIVATE KEY", DEMO_KEYS.getPrivate().getEncoded());
    Path requesterPub =
        write(dir.resolve("other-bank.pub"), "PUBLIC KEY", REQUESTER_KEYS.getPublic().getEncoded());

    registry.add("demo.sandbox-out", dir::toString);
    registry.add("demo.scheme.keys.other-bank", requesterPub::toString);
    registry.add("demo.scheme.key-owners.other-bank", () -> "other-bank");
    registry.add("demo.sandbox-url", () -> sandbox.baseUri().toString());
    registry.add("demo.requester.attempt-timeout", () -> "600ms");
    registry.add("demo.requester.deadline", () -> "1500ms");
    registry.add("demo.eu.attempt-timeout", () -> "600ms");
    registry.add("demo.eu.deadline", () -> "1500ms");
    requesterCertificate =
        Files.readString(dir.resolve("client.crt"))
            .replaceAll("-----[A-Z ]+-----", "")
            .replaceAll("\\s", "");

    // The responder signs its answers, as in production.
    registry.add("payeematch.responder.signing.enabled", () -> "true");
    registry.add("payeematch.responder.signing.algorithm", () -> "ES256");
    registry.add("payeematch.responder.signing.kid", () -> "demo-bank");
    registry.add("payeematch.responder.signing.private-key", () -> demoKey.toUri().toString());
  }

  @AfterAll
  static void stop() {
    if (sandbox != null) {
      sandbox.close();
    }
  }

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  // ---- Answering: another institution checks a name with Demo Bank ----

  @Test
  void exactNameMatchesAndTheAnswerIsSigned() throws Exception {
    HttpResponse<String> response = responder("20000001", "Amelia Hughes", "PERSONAL", true);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(json(response).get("outcome").asString()).isEqualTo("MATCH");

    String signature = response.headers().firstValue("x-jws-signature").orElseThrow();
    DetachedJwsVerifier.builder(
            kid -> kid.equals("demo-bank") ? Optional.of(DEMO_KEYS.getPublic()) : Optional.empty())
        .build()
        .verify(signature, response.body().getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void closeMatchReturnsTheRegisteredName() throws Exception {
    JsonNode answer = json(responder("20000001", "Amelia Hughs", "PERSONAL", true));
    assertThat(answer.get("outcome").asString()).isEqualTo("CLOSE_MATCH");
    assertThat(answer.get("reasonCode").asString()).isEqualTo("MBAM");
    assertThat(answer.get("accountName").asString()).isEqualTo("Amelia Hughes");
  }

  @Test
  void tradingNameJointHolderAndAccountStatus() throws Exception {
    // A trading name is a close match that returns the trading name, so the payer can confirm.
    JsonNode trading = json(responder("20000003", "Riverside Bakes", "BUSINESS", true));
    assertThat(trading.get("outcome").asString()).isEqualTo("CLOSE_MATCH");
    assertThat(trading.get("accountName").asString()).isEqualTo("Riverside Bakes");
    assertThat(outcome(responder("20000003", "Riverside Bakery Ltd", "BUSINESS", true)))
        .isEqualTo("MATCH");
    assertThat(outcome(responder("20000002", "Grace Wright", "PERSONAL", true))).isEqualTo("MATCH");
    assertThat(reason(responder("20000005", "Sophie Turner", "PERSONAL", true))).isEqualTo("OPTO");
    assertThat(reason(responder("20000006", "Harry Evans", "PERSONAL", true))).isEqualTo("AC01");
    assertThat(reason(responder("20000007", "Chloe Baker", "PERSONAL", true))).isEqualTo("CASS");
    assertThat(reason(responder("29999999", "Amelia Hughes", "PERSONAL", true))).isEqualTo("AC01");
  }

  @Test
  void unsignedRequestIsRefused() throws Exception {
    HttpResponse<String> response = responder("20000001", "Amelia Hughes", "PERSONAL", false);
    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).doesNotContain("Amelia");
  }

  @Test
  void requestSignedWithAnotherParticipantsKeyIsRefused() throws Exception {
    HttpResponse<String> response =
        responder("20000001", "Amelia Hughes", "PERSONAL", true, "third-bank");
    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).doesNotContain("Amelia");
  }

  // ---- Sending: Demo Bank's payment screen checks a payee held by the sandbox ----

  @Test
  void payeeWhoseNameMatchesCanBePaid() throws Exception {
    JsonNode view = payeeCheck(SandboxScenarios.PERSONAL, "Jonathan Smith", "PERSONAL");
    assertThat(view.get("action").asString()).isEqualTo("PROCEED");
    assertThat(view.get("outcome").asString()).isEqualTo("MATCH");
    assertThat(view.get("checkId").asString()).isNotBlank();
  }

  @Test
  void closeMatchShowsTheNameToConfirm() throws Exception {
    JsonNode view = payeeCheck(SandboxScenarios.PERSONAL, "Jonathon Smith", "PERSONAL");
    assertThat(view.get("action").asString()).isEqualTo("REVIEW");
    assertThat(view.get("accountName").asString()).isEqualTo("Jonathan Smith");
    assertThat(view.get("message").asString()).contains("Jonathan Smith");
  }

  @Test
  void wrongAccountTypeAsksForAReview() throws Exception {
    JsonNode view = payeeCheck(SandboxScenarios.BUSINESS, "Acme Trading Ltd", "PERSONAL");
    assertThat(view.get("action").asString()).isEqualTo("REVIEW");
    assertThat(view.get("reasonCode").asString()).isEqualTo("BANM");
  }

  @Test
  void differentNameIsAWarning() throws Exception {
    JsonNode view = payeeCheck(SandboxScenarios.PERSONAL, "Margaret Collins", "PERSONAL");
    assertThat(view.get("action").asString()).isEqualTo("WARN");
    assertThat(view.has("accountName") && !view.get("accountName").isNull()).isFalse();
  }

  @Test
  void optedOutAndTimedOutChecksAreNotAPass() throws Exception {
    JsonNode optedOut = payeeCheck(SandboxScenarios.OPTED_OUT, "Jane Doe", "PERSONAL");
    assertThat(optedOut.get("action").asString()).isEqualTo("UNABLE");
    assertThat(optedOut.get("reasonCode").asString()).isEqualTo("OPTO");

    JsonNode timedOut = payeeCheck(SandboxScenarios.FAULT_TIMEOUT, "Someone", "PERSONAL");
    assertThat(timedOut.get("action").asString()).isEqualTo("UNABLE");
    assertThat(timedOut.get("outcome").asString()).isEqualTo("NOT_POSSIBLE");
    assertThat(timedOut.get("failure").asString()).isEqualTo("TIMEOUT");
  }

  @Test
  void sortCodeWithNoKnownInstitutionCannotBeChecked() throws Exception {
    JsonNode view =
        JSON.readTree(
            post(
                    "/api/payee-checks",
                    "{\"sortCode\":\"99-00-00\",\"accountNumber\":\"12345678\","
                        + "\"name\":\"Jane Doe\",\"accountType\":\"PERSONAL\"}")
                .body());
    assertThat(view.get("action").asString()).isEqualTo("UNABLE");
    assertThat(view.get("failure").asString()).isEqualTo("NOT_IN_DIRECTORY");
  }

  @Test
  void invalidDetailsAreRefusedWithoutEchoingThem() throws Exception {
    HttpResponse<String> response =
        post(
            "/api/payee-checks",
            "{\"sortCode\":\"12-34\",\"accountNumber\":\"10000001\","
                + "\"name\":\"Jonathan Smith\",\"accountType\":\"PERSONAL\"}");
    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).contains("sort code").doesNotContain("12-34");

    response =
        post(
            "/api/payee-checks",
            "{\"sortCode\":\"112233\",\"accountNumber\":\"10000001\","
                + "\"name\":\"Jonathan Smith\",\"accountType\":\"CHARITY\"}");
    assertThat(response.statusCode()).isEqualTo(400);
  }

  @Test
  void healthIsUp() throws Exception {
    HttpResponse<String> response =
        http.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(json(response).get("status").asString()).isEqualTo("UP");
  }

  // ---- EU answering: another PSP verifies a payee at Demo Bank's euro branch ----

  private static final Bic DEMO_BIC = Bic.parse("DEMODEF0XXX");

  @Test
  void euNameMatchesAndCloseMatchReturnsTheNameHeld() throws Exception {
    HttpResponse<String> exact = euResponder("DE79000000020000000001", "Katharina Weber");
    assertThat(exact.statusCode()).as(exact.body()).isEqualTo(200);
    assertThat(json(exact).get("partyNameMatch").asString()).isEqualTo("MTCH");
    assertThat(exact.headers().firstValue("X-Request-ID")).isPresent();

    // The other gendered form of the surname is close; the name comes back in basic Latin.
    JsonNode close = json(euResponder("DE95000000020000000004", "Jana Novak"));
    assertThat(close.get("partyNameMatch").asString()).isEqualTo("CMTC");
    assertThat(close.get("matchedName").asString()).isEqualTo("Jana Novakova");

    // Without a character agreement a name outside basic Latin is refused, not matched.
    HttpResponse<String> accented = euResponder("DE95000000020000000004", "Jana Novák");
    assertThat(accented.statusCode()).isEqualTo(400);
    assertThat(json(accented).get("code").asString()).isEqualTo("FORMAT_ERROR");

    assertThat(
            json(euResponder("DE52000000020000000002", "Jonas Fischer"))
                .get("partyNameMatch")
                .asString())
        .isEqualTo("MTCH");
    assertThat(
            json(euResponder("DE25000000020000000003", "Lindner Tools"))
                .get("partyNameMatch")
                .asString())
        .isEqualTo("MTCH");
    assertThat(
            json(euResponder("DE79000000020000000001", "Markus Weber"))
                .get("partyNameMatch")
                .asString())
        .isEqualTo("NMTC");
  }

  @Test
  void euClosedOrUnknownAccountIsNotPossible() throws Exception {
    assertThat(
            json(euResponder("DE68000000020000000005", "Felix Braun"))
                .get("partyNameMatch")
                .asString())
        .isEqualTo("NOAP");
    assertThat(
            json(euResponder("DE14000000020000000007", "Felix Braun"))
                .get("partyNameMatch")
                .asString())
        .isEqualTo("NOAP");
  }

  @Test
  void euLeiIsChecked() throws Exception {
    VopCheck check =
        VopCheck.ofIdentifier(
            Iban.parse("DE25000000020000000003"),
            PartyIdentifier.lei(EuLedger.LINDNER_LEI),
            DEMO_BIC,
            SandboxEuScenarios.REQUESTER_BIC);
    assertThat(json(euResponder(check, requesterCertificate)).get("partyIdMatch").asString())
        .isEqualTo("MTCH");
  }

  @Test
  void euRequestWithoutACertificateIsRefused() throws Exception {
    VopCheck check =
        VopCheck.ofName(
            Iban.parse("DE79000000020000000001"),
            "Katharina Weber",
            DEMO_BIC,
            SandboxEuScenarios.REQUESTER_BIC);
    HttpResponse<String> response = euResponder(check, null);
    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(json(response).get("code").asString()).isEqualTo("CLIENT_INVALID");
    assertThat(response.body()).doesNotContain("Katharina");
  }

  // ---- EU sending: Demo Bank's payment screen verifies a payee held by the sandbox ----

  @Test
  void euPayeeWhoseNameMatchesCanBePaid() throws Exception {
    JsonNode view = euPayeeCheck(SandboxEuScenarios.PERSONAL, "Juergen Mueller", null);
    assertThat(view.get("action").asString()).isEqualTo("PROCEED");
    assertThat(view.get("reasonCode").asString()).isEqualTo("MTCH");
    assertThat(view.get("checkId").asString()).isNotBlank();
  }

  @Test
  void euCloseMatchShowsTheNameToConfirm() throws Exception {
    JsonNode view = euPayeeCheck(SandboxEuScenarios.PERSONAL, "Jurgen Mueler", null);
    assertThat(view.get("action").asString()).isEqualTo("REVIEW");
    assertThat(view.get("reasonCode").asString()).isEqualTo("CMTC");
    assertThat(view.get("message").asString()).contains(view.get("accountName").asString());
  }

  @Test
  void euLeiOfABusinessMatches() throws Exception {
    JsonNode view = euPayeeCheck(SandboxEuScenarios.BUSINESS, null, SandboxEuScenarios.LEI.value());
    assertThat(view.get("action").asString()).isEqualTo("PROCEED");
    assertThat(view.get("headline").asString()).contains("identification code");
  }

  @Test
  void euChecksThatCannotBeDoneAreNotAPass() throws Exception {
    JsonNode unknown = euPayeeCheck(SandboxEuScenarios.UNKNOWN, "Anna Becker", null);
    assertThat(unknown.get("action").asString()).isEqualTo("UNABLE");
    assertThat(unknown.get("reasonCode").asString()).isEqualTo("NOAP");

    JsonNode outside = euPayeeCheck(SandboxEuScenarios.NOT_IN_SCHEME, "Anna Becker", null);
    assertThat(outside.get("action").asString()).isEqualTo("UNABLE");
    assertThat(outside.get("failure").asString()).isEqualTo("NOT_IN_DIRECTORY");

    JsonNode timedOut = euPayeeCheck(SandboxEuScenarios.FAULT_TIMEOUT, "Anna Becker", null);
    assertThat(timedOut.get("action").asString()).isEqualTo("UNABLE");
    assertThat(timedOut.get("failure").asString()).isEqualTo("TIMEOUT");

    // Rulebook PT-01.07 and PT-01.07R: for No Match, not possible and no answer, the payer is told
    // that paying may send the money to an account not held by the payee.
    for (JsonNode view : List.of(unknown, outside, timedOut)) {
      assertThat(view.get("message").asString()).contains("not held by");
    }
  }

  @Test
  void euInvalidDetailsAreRefusedWithoutEchoingThem() throws Exception {
    HttpResponse<String> response =
        post("/api/eu/payee-checks", "{\"iban\":\"DE00123\",\"name\":\"Jurgen Muller\"}");
    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).contains("IBAN").doesNotContain("DE00123");

    response =
        post(
            "/api/eu/payee-checks",
            "{\"iban\":\"DE44000000010000000001\",\"name\":\"Jurgen Muller\","
                + "\"lei\":\"5299009N8OZ9BFHT6V31\"}");
    assertThat(response.statusCode()).isEqualTo(400);
  }

  // ---- Logs: nothing about a payee is written ----

  /**
   * Names, IBANs, account numbers and a LEI that the flows below send; none may reach a log line.
   */
  private static final List<String> SENSITIVE =
      List.of(
          "Amelia Hughes",
          "Amelia Hughs",
          "Amelia",
          "Jürgen Müller",
          "Katharina",
          "Riverside",
          "Riverside Bakes",
          "Katharina Weber",
          "Katharina Webr",
          "Zora Zebrowski",
          "Quentin Quimby",
          "Jonathan Smith",
          "Jurgen Muller",
          "Jurgen Mueler",
          "DE79000000020000000001",
          "DE44000000010000000001",
          "DE00123",
          "20000001",
          "10000001",
          "5299009N8OZ9BFHT6V31");

  /**
   * Rulebook 4.7 item 19 and 4.8 item 17: request data is processed and kept only to answer it and
   * for disputes. Every path a payee name or account takes through Demo Bank, with debug logging on
   * for the library and for Spring MVC, must leave no name, IBAN, account number or LEI in a log
   * line.
   */
  @Test
  void noNameIbanOrAccountReachesALogLine() throws Exception {
    ch.qos.logback.classic.Logger root =
        (ch.qos.logback.classic.Logger)
            org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    ch.qos.logback.classic.Logger lib =
        (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("com.khatechlabs");
    ch.qos.logback.classic.Logger web =
        (ch.qos.logback.classic.Logger)
            org.slf4j.LoggerFactory.getLogger("org.springframework.web");
    ch.qos.logback.classic.Level libLevel = lib.getLevel();
    ch.qos.logback.classic.Level webLevel = web.getLevel();
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs =
        new ch.qos.logback.core.read.ListAppender<>();
    logs.start();
    root.addAppender(logs);
    lib.setLevel(ch.qos.logback.classic.Level.DEBUG);
    web.setLevel(ch.qos.logback.classic.Level.DEBUG);
    try {
      // UK answering: good, close, unsigned, malformed and wrongly typed bodies.
      responder("20000001", "Amelia Hughes", "PERSONAL", true);
      responder("20000001", "Amelia Hughs", "PERSONAL", true);
      responder("20000003", "Riverside Bakes", "BUSINESS", true);
      responder("20000001", "Amelia Hughes", "PERSONAL", false);
      rawPost(
          "/payee-match/uk/cop",
          "{\"sortCode\":\""
              + Ledger.SORT_CODE
              + "\",\"accountNumber\":\"20000001\",\"name\":\"Zora Zebrowski\",",
          "application/json");
      rawPost("/payee-match/uk/cop", "name=Quentin Quimby&accountNumber=20000001", "text/plain");
      // EU answering: good, close, no certificate, malformed, and a body that breaks the schema.
      euResponder("DE79000000020000000001", "Katharina Weber");
      euResponder("DE79000000020000000001", "Katharina Webr");
      euResponder(
          VopCheck.ofName(
              Iban.parse("DE79000000020000000001"),
              "Katharina Weber",
              DEMO_BIC,
              SandboxEuScenarios.REQUESTER_BIC),
          null);
      rawPost(
          "/vop/v1/payee-verifications",
          "{\"creditorAccount\":{\"iban\":\"DE79000000020000000001\"},\"name\":\"Zora Zebrowski\",",
          "application/json");
      rawPost(
          "/vop/v1/payee-verifications",
          "{\"party\":{\"name\":\"Quentin Quimby\"},\"creditorAccount\":{\"iban\":\"DE79000000020000000001\"}}",
          "application/json");
      // Payment screen, UK and EU: good, close, invalid and malformed forms.
      post(
          "/api/payee-checks",
          "{\"sortCode\":\"112233\",\"accountNumber\":\"10000001\",\"name\":\"Jonathan Smith\","
              + "\"accountType\":\"PERSONAL\"}");
      post(
          "/api/payee-checks",
          "{\"sortCode\":\"12-34\",\"accountNumber\":\"10000001\",\"name\":\"Jonathan Smith\","
              + "\"accountType\":\"PERSONAL\"}");
      post("/api/payee-checks", "{\"name\":\"Zora Zebrowski\",");
      post(
          "/api/eu/payee-checks",
          "{\"iban\":\"DE44000000010000000001\",\"name\":\"Jurgen Muller\"}");
      post(
          "/api/eu/payee-checks",
          "{\"iban\":\"DE44000000010000000001\",\"name\":\"Jurgen Mueler\"}");
      post(
          "/api/eu/payee-checks",
          "{\"iban\":\"DE44000000010000000001\",\"lei\":\"5299009N8OZ9BFHT6V31\"}");
      post("/api/eu/payee-checks", "{\"iban\":\"DE00123\",\"name\":\"Jurgen Muller\"}");
      post(
          "/api/eu/payee-checks",
          "{\"iban\":\"DE44000000010000000001\",\"name\":\"Zora Zebrowski\",");
    } finally {
      root.detachAppender(logs);
      lib.setLevel(libLevel);
      web.setLevel(webLevel);
    }

    List<String> leaks = new java.util.ArrayList<>();
    for (ch.qos.logback.classic.spi.ILoggingEvent e : logs.list) {
      StringBuilder text = new StringBuilder(e.getFormattedMessage());
      for (ch.qos.logback.classic.spi.IThrowableProxy t = e.getThrowableProxy();
          t != null;
          t = t.getCause()) {
        text.append(' ').append(t.getMessage());
      }
      for (String s : SENSITIVE) {
        if (text.toString().contains(s)) {
          leaks.add(e.getLoggerName() + " [" + e.getLevel() + "] has " + s);
        }
      }
    }
    assertThat(logs.list).as("something was logged at all").isNotEmpty();
    assertThat(leaks).isEmpty();
  }

  private HttpResponse<String> rawPost(String path, String body, String contentType)
      throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", contentType)
            .header("x-client-id", "other-bank")
            .header("x-client-cert", requesterCertificate)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  // ---- Helpers ----

  private HttpResponse<String> euResponder(String iban, String name) throws Exception {
    VopCheck check =
        VopCheck.ofName(Iban.parse(iban), name, DEMO_BIC, SandboxEuScenarios.REQUESTER_BIC);
    return euResponder(check, requesterCertificate);
  }

  private HttpResponse<String> euResponder(VopCheck check, String certificate) throws Exception {
    VopWire.Request body = EpcVopCodec.encodeRequest(check);
    HttpRequest.Builder rb =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/vop/v1/payee-verifications"))
            .header("Content-Type", "application/json")
            .header(VopWire.REQUEST_ID, EpcVopCodec.requestIdHeader(check))
            .header(VopWire.REQUEST_TIMESTAMP, EpcVopCodec.timestampHeader(check))
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    if (certificate != null) {
      rb.header("x-client-cert", certificate);
    }
    return http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode euPayeeCheck(Iban iban, String name, String lei) throws Exception {
    String body =
        "{\"iban\":\""
            + iban.value()
            + "\""
            + (name == null ? "" : ",\"name\":\"" + name + "\"")
            + (lei == null ? "" : ",\"lei\":\"" + lei + "\"")
            + "}";
    HttpResponse<String> response = post("/api/eu/payee-checks", body);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  private HttpResponse<String> responder(String number, String name, String type, boolean signed)
      throws Exception {
    return responder(number, name, type, signed, "other-bank");
  }

  private HttpResponse<String> responder(
      String number, String name, String type, boolean signed, String clientId) throws Exception {
    String body =
        "{\"sortCode\":\""
            + Ledger.SORT_CODE
            + "\",\"accountNumber\":\""
            + number
            + "\",\"name\":\""
            + name
            + "\",\"accountType\":\""
            + type
            + "\"}";
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    HttpRequest.Builder rb =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/payee-match/uk/cop"))
            .header("Content-Type", "application/json")
            .header("x-client-id", clientId)
            .POST(HttpRequest.BodyPublishers.ofByteArray(bytes));
    if (signed) {
      rb.header(
          "x-jws-signature",
          DetachedJwsSigner.builder(REQUESTER_KEYS.getPrivate(), JwsAlgorithm.ES256, "other-bank")
              .build()
              .sign(bytes));
    }
    return http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode payeeCheck(UkAccount account, String name, String type) throws Exception {
    HttpResponse<String> response =
        post(
            "/api/payee-checks",
            "{\"sortCode\":\""
                + account.sortCode().digits()
                + "\",\"accountNumber\":\""
                + account.accountNumber()
                + "\",\"name\":\""
                + name
                + "\",\"accountType\":\""
                + type
                + "\"}");
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  private HttpResponse<String> post(String path, String body) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static JsonNode json(HttpResponse<String> response) {
    return JSON.readTree(response.body());
  }

  private static String outcome(HttpResponse<String> response) {
    return json(response).get("outcome").asString();
  }

  private static String reason(HttpResponse<String> response) {
    return json(response).get("reasonCode").asString();
  }

  private static KeyPair ecKeys() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    return g.generateKeyPair();
  }

  private static Path write(Path file, String type, byte[] der) throws Exception {
    String pem =
        "-----BEGIN "
            + type
            + "-----\n"
            + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
            + "\n-----END "
            + type
            + "-----\n";
    Files.writeString(file, pem, StandardCharsets.US_ASCII);
    file.toFile().deleteOnExit();
    return file;
  }
}
