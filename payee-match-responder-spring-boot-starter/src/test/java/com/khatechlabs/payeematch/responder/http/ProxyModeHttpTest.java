package com.khatechlabs.payeematch.responder.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.khatechlabs.payeematch.responder.CheckRecord;
import com.khatechlabs.payeematch.responder.Fixtures;
import com.khatechlabs.payeematch.responder.SignerCheck;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.jws.PublicKeyResolver;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the UK responder endpoint in proxy mode over HTTP.
 *
 * @author Navjyot Joshi
 */
/** Proxy mode over real HTTP, with signed requests and answers. */
@SpringBootTest(
    classes = {TestApplication.class, ProxyModeHttpTest.Keys.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "payeematch.responder.mode=proxy",
      "payeematch.responder.proxy.client-id-header=x-client-id",
      "payeematch.responder.signing.kid=responder-1",
      "payeematch.responder.signing.algorithm=ES256",
      "payeematch.responder.audit.identifier-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE="
    })
class ProxyModeHttpTest {

  private static final KeyPair REQUESTER;
  private static final KeyPair RESPONDER;

  static {
    try {
      REQUESTER = Fixtures.ecKeys();
      RESPONDER = Fixtures.ecKeys();
    } catch (GeneralSecurityException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** Finds the requester's public key, as a scheme directory would. */
  @TestConfiguration
  static class Keys {
    @Bean
    PublicKeyResolver requesterKeys() {
      return kid -> kid.equals("bank-a-1") ? Optional.of(REQUESTER.getPublic()) : Optional.empty();
    }

    /** Key bank-a-1 belongs to bank-a. */
    @Bean
    SignerCheck keyOwners() {
      return SignerCheck.keyOwner(
          kid -> kid.equals("bank-a-1") ? Optional.of("bank-a") : Optional.empty());
    }
  }

  @DynamicPropertySource
  static void signingKey(DynamicPropertyRegistry registry) throws Exception {
    Path file = Files.createTempFile("responder", ".pem");
    file.toFile().deleteOnExit();
    Files.writeString(file, Fixtures.pemKey(RESPONDER));
    registry.add("payeematch.responder.signing.private-key", () -> file.toUri().toString());
  }

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @BeforeEach
  void clear() {
    TestApplication.RECORDS.clear();
  }

  private HttpResponse<byte[]> post(byte[] body, String signature) throws Exception {
    return post(body, signature, "bank-a");
  }

  private HttpResponse<byte[]> post(byte[] body, String signature, String clientId)
      throws Exception {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/payee-match/uk/cop"))
            .header("Content-Type", "application/json")
            .header("x-client-id", clientId)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
    if (signature != null) {
      b.header("x-jws-signature", signature);
    }
    return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
  }

  private static String sign(byte[] body) {
    return DetachedJwsSigner.builder(REQUESTER.getPrivate(), JwsAlgorithm.ES256, "bank-a-1")
        .build()
        .sign(body);
  }

  @Test
  void signedCheckGetsASignedAnswer() throws Exception {
    byte[] body = Fixtures.body("12345678", "Jonathon Smith", "personal");
    HttpResponse<byte[]> res = post(body, sign(body));

    assertThat(res.statusCode()).isEqualTo(200);
    assertThat(res.headers().firstValue("Content-Type"))
        .hasValueSatisfying(v -> assertThat(v).startsWith("application/json"));
    assertThat(res.headers().firstValue("Cache-Control")).contains("no-store");
    JsonNode json = new JsonMapper().readTree(res.body());
    assertThat(json.get("reasonCode").asString()).isEqualTo("MBAM");
    assertThat(json.get("accountName").asString()).isEqualTo("Jonathan Smith");

    // The signature covers the exact bytes received.
    String signature = res.headers().firstValue("x-jws-signature").orElseThrow();
    DetachedJwsVerifier.builder(
            kid ->
                kid.equals("responder-1") ? Optional.of(RESPONDER.getPublic()) : Optional.empty())
        .build()
        .verify(signature, res.body());

    assertThat(TestApplication.RECORDS)
        .singleElement()
        .satisfies(
            r -> {
              assertThat(r.clientId()).contains("bank-a");
              assertThat(r.reasonCode()).contains("MBAM");
              assertThat(r.accountReference()).isPresent();
            });
  }

  @Test
  void unsignedCheckIsRefused() throws Exception {
    HttpResponse<byte[]> res = post(Fixtures.body("12345678", "Jonathan Smith", null), null);

    assertThat(res.statusCode()).isEqualTo(400);
    assertThat(res.headers().firstValue("Content-Type"))
        .hasValueSatisfying(v -> assertThat(v).startsWith("application/problem+json"));
    assertThat(new String(res.body(), StandardCharsets.UTF_8)).contains("Invalid signature");
    assertThat(TestApplication.RECORDS).extracting(CheckRecord::status).containsExactly(400);
  }

  @Test
  void checkSignedWithAnotherParticipantsKeyIsForbidden() throws Exception {
    byte[] body = Fixtures.body("12345678", "Jonathan Smith", null);
    HttpResponse<byte[]> res = post(body, sign(body), "bank-b");

    assertThat(res.statusCode()).isEqualTo(403);
    assertThat(new String(res.body(), StandardCharsets.UTF_8))
        .contains("Signing key does not belong to the requester");
    assertThat(TestApplication.RECORDS)
        .singleElement()
        .satisfies(
            r -> {
              assertThat(r.clientId()).contains("bank-b");
              assertThat(r.status()).isEqualTo(403);
            });
  }

  @Test
  void oversizedBodyIsRefused() throws Exception {
    byte[] body = new byte[20 * 1024];
    HttpResponse<byte[]> res = post(body, sign(body));
    assertThat(res.statusCode()).isEqualTo(413);
  }
}
