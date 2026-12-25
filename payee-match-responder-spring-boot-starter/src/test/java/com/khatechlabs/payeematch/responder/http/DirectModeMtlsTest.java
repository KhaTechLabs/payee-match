package com.khatechlabs.payeematch.responder.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.responder.Fixtures;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Tests the responder in direct mode, which terminates mutual TLS itself.
 *
 * @author Navjyot Joshi
 */
/** Direct mode over a real mutual TLS connection. */
@SpringBootTest(
    classes = TestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "payeematch.responder.mode=direct",
      "payeematch.responder.signing.enabled=false",
      "server.ssl.client-auth=need"
    })
class DirectModeMtlsTest {

  private static TestPki.Issued ca;
  private static TestPki.Issued bankA;
  private static TestPki.Issued bankB;

  @DynamicPropertySource
  static void tls(DynamicPropertyRegistry registry) throws Exception {
    Path dir = Files.createTempDirectory("mtls");
    dir.toFile().deleteOnExit();
    ca = TestPki.authority();
    TestPki.Issued server = TestPki.leaf("CN=localhost", ca);
    bankA = TestPki.leaf("CN=bank-a", ca);
    bankB = TestPki.leaf("CN=bank-b", ca);
    TestPki.write(dir, "ca", ca);
    TestPki.write(dir, "server", server);
    registry.add("server.ssl.certificate", () -> dir.resolve("server.crt").toUri().toString());
    registry.add(
        "server.ssl.certificate-private-key", () -> dir.resolve("server.key").toUri().toString());
    registry.add("server.ssl.trust-certificate", () -> dir.resolve("ca.crt").toUri().toString());
  }

  @LocalServerPort int port;

  private HttpResponse<String> post(TestPki.Issued client, String token) throws Exception {
    HttpClient http = HttpClient.newBuilder().sslContext(TestPki.clientContext(ca, client)).build();
    HttpRequest.Builder b =
        HttpRequest.newBuilder(URI.create("https://localhost:" + port + "/payee-match/uk/cop"))
            .header("Content-Type", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofByteArray(
                    Fixtures.body("12345678", "Jonathan Smith", "personal")));
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  @Test
  void clientWithCertificateAndTokenIsAnswered() throws Exception {
    HttpResponse<String> res = post(bankA, "t-1");
    assertThat(res.statusCode()).isEqualTo(200);
    assertThat(res.body()).contains("\"MATCH\"");
  }

  @Test
  void missingTokenIsRefused() throws Exception {
    HttpResponse<String> res = post(bankA, null);
    assertThat(res.statusCode()).isEqualTo(401);
    assertThat(res.headers().firstValue("WWW-Authenticate")).contains("Bearer");
  }

  @Test
  void tokenFromAnotherClientIsRefused() throws Exception {
    // bank-b holds a valid certificate but presents bank-a's token.
    assertThat(post(bankB, "t-1").statusCode()).isEqualTo(401);
  }

  @Test
  void clientWithoutCertificateCannotConnect() {
    assertThrows(IOException.class, () -> post(null, "t-1"));
  }
}
