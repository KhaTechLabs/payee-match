package com.khatechlabs.payeematch.responder.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.RegisteredAccount;
import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopAccountLookup;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopTimestamp;
import com.khatechlabs.payeematch.responder.EuAccountDirectory;
import com.khatechlabs.payeematch.responder.Psd2TestCertificates;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

/**
 * Tests the EU responder endpoint in proxy mode over HTTP.
 *
 * @author Navjyot Joshi
 */
/** The EU endpoint over real HTTP, behind a gateway that forwards the client certificate. */
@SpringBootTest(
    classes = {TestApplication.class, EuProxyModeHttpTest.Eu.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "payeematch.responder.enabled=false",
      "payeematch.responder.mode=proxy",
      "payeematch.responder.eu.enabled=true",
      "payeematch.responder.eu.client-certificate-header=x-client-cert",
      "payeematch.responder.eu.bics=COBADEFFXXX",
      "payeematch.responder.eu.identification-schemes=LEI",
      "payeematch.responder.audit.identifier-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE="
    })
class EuProxyModeHttpTest {

  private static final String IBAN = "DE89370400440532013000";
  private static X509Certificate requester;

  /** The EU institution's account and directory lookups. */
  @TestConfiguration
  static class Eu {
    @Bean
    EuAccountDirectory euAccounts() {
      return (iban, info) ->
          iban.value().equals(IBAN)
              ? VopAccountLookup.found(RegisteredAccount.of("Jürgen Müller", AccountType.PERSONAL))
              : VopAccountLookup.notFound();
    }

    @Bean
    EpcDirectory epcDirectory() {
      return StaticEpcDirectory.of(
          List.of(
              new VopParticipant(
                  new Bic("BNPAFRPPXXX"), Set.of("PSDFR-ACPR-30004"), Optional.empty(), Set.of())));
    }
  }

  @BeforeAll
  static void certificate() throws Exception {
    requester = Psd2TestCertificates.create("PSDFR-ACPR-30004", true);
  }

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @BeforeEach
  void clear() {
    TestApplication.RECORDS.clear();
  }

  private static String body(String name) {
    return "{\"party\":{\"name\":\""
        + name
        + "\"},\"partyAccount\":{\"iban\":\""
        + IBAN
        + "\"},\"partyAgent\":{\"financialInstitutionId\":{\"bicfi\":\"COBADEFFXXX\"}},"
        + "\"requestingAgent\":{\"financialInstitutionId\":{\"bicfi\":\"BNPAFRPPXXX\"}}}";
  }

  private static String pem(X509Certificate c) throws Exception {
    return "-----BEGIN CERTIFICATE-----\n"
        + Base64.getMimeEncoder().encodeToString(c.getEncoded())
        + "\n-----END CERTIFICATE-----\n";
  }

  private HttpResponse<String> post(String body, String id, String certificateHeader)
      throws Exception {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/vop/v1/payee-verifications"))
            .header("Content-Type", "application/json")
            .header("X-Request-ID", id)
            .header("X-Request-Timestamp", VopTimestamp.format(Instant.now()))
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (certificateHeader != null) {
      b.header("x-client-cert", certificateHeader);
    }
    return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  @Test
  void answersWithTheCertificateForwardedAsUrlEncodedPem() throws Exception {
    String id = UUID.randomUUID().toString();
    HttpResponse<String> res =
        post(
            body("Juergen Mueller"), id, URLEncoder.encode(pem(requester), StandardCharsets.UTF_8));
    assertThat(res.statusCode()).isEqualTo(200);
    assertThat(res.body()).isEqualTo("{\"partyNameMatch\":\"MTCH\"}");
    assertThat(res.headers().firstValue("Content-Type"))
        .hasValueSatisfying(v -> assertThat(v).startsWith("application/json"));
    assertThat(res.headers().firstValue("X-Request-ID")).hasValue(id);
    assertThat(res.headers().firstValue("X-Response-Timestamp")).isPresent();
    assertThat(TestApplication.RECORDS).hasSize(1);
    assertThat(TestApplication.RECORDS.get(0).clientId()).hasValue("BNPAFRPPXXX");
  }

  @Test
  void acceptsTheCertificateAsBase64Der() throws Exception {
    String der = Base64.getEncoder().encodeToString(requester.getEncoded());
    HttpResponse<String> res = post(body("J. Muller"), UUID.randomUUID().toString(), der);
    assertThat(res.statusCode()).isEqualTo(200);
    assertThat(res.body())
        .isEqualTo("{\"partyNameMatch\":\"CMTC\",\"matchedName\":\"Jurgen Muller\"}");
  }

  @Test
  void refusesARequestWithoutACertificate() throws Exception {
    HttpResponse<String> res = post(body("Jurgen Muller"), UUID.randomUUID().toString(), null);
    assertThat(res.statusCode()).isEqualTo(401);
    assertThat(res.headers().firstValue("Content-Type"))
        .hasValueSatisfying(v -> assertThat(v).startsWith("application/problem+json"));
    assertThat(res.body()).contains("\"code\":\"CLIENT_INVALID\"");
    HttpResponse<String> garbage =
        post(body("Jurgen Muller"), UUID.randomUUID().toString(), "not-a-certificate");
    assertThat(garbage.statusCode()).isEqualTo(401);
  }

  @Test
  void rejectsAnUnknownField() throws Exception {
    HttpResponse<String> res =
        post(
            body("Jurgen Muller").replace("\"party\":{", "\"party\":{\"x\":1,"),
            UUID.randomUUID().toString(),
            URLEncoder.encode(pem(requester), StandardCharsets.UTF_8));
    assertThat(res.statusCode()).isEqualTo(400);
    assertThat(res.body()).contains("\"code\":\"FORMAT_ERROR\"").doesNotContain("Müller");
  }
}
