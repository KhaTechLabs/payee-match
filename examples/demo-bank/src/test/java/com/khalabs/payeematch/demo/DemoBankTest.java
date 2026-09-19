package com.khalabs.payeematch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.khalabs.payeematch.demo.ledger.Ledger;
import com.khalabs.payeematch.protocol.uk.UkAccount;
import com.khalabs.payeematch.sandbox.PayeeMatchSandbox;
import com.khalabs.payeematch.sandbox.SandboxScenarios;
import com.khalabs.payeematch.security.jws.DetachedJwsSigner;
import com.khalabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khalabs.payeematch.security.jws.JwsAlgorithm;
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

  // ---- Helpers ----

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
