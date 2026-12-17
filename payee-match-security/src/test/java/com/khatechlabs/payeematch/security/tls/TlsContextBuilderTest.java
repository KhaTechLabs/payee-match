package com.khatechlabs.payeematch.security.tls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.security.TestPki;
import com.khatechlabs.payeematch.security.TestPki.Issued;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.spec.InvalidKeySpecException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Mutual TLS against a local HTTPS server that demands a client certificate from its CA.
 *
 * @author Navjyot Joshi
 */
class TlsContextBuilderTest {

  private static final char[] PASSWORD = "changeit".toCharArray();

  @TempDir static Path dir;

  private static Issued ca;
  private static Issued client;
  private static HttpsServer server;
  private static URI uri;

  @BeforeAll
  static void startServer() throws Exception {
    ca = TestPki.authority("CN=Test Scheme CA");
    Issued serverCert = TestPki.leaf("CN=localhost", ca, Duration.ofDays(30));
    client = TestPki.leaf("CN=Test Bank", ca, Duration.ofDays(30));
    // Files every test may use, written once so test order does not matter.
    TestPki.pem(dir.resolve("client.pem"), client.certificate(), ca.certificate());
    TestPki.pemKey(dir.resolve("client.key"), client.keys());
    TestPki.pkcs12(dir.resolve("client.p12"), PASSWORD, client, ca);

    TlsSetup serverTls =
        TlsContextBuilder.create()
            .pem(
                TestPki.pem(dir.resolve("server.pem"), serverCert.certificate(), ca.certificate()),
                TestPki.pemKey(dir.resolve("server.key"), serverCert.keys()))
            .trustPem(TestPki.pem(dir.resolve("ca.pem"), ca.certificate()))
            .build();
    server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setHttpsConfigurator(
        new HttpsConfigurator(serverTls.context()) {
          @Override
          public void configure(HttpsParameters params) {
            params.setSSLParameters(serverTls.parameters());
          }
        });
    server.createContext(
        "/",
        exchange -> {
          byte[] body = "ok".getBytes(StandardCharsets.US_ASCII);
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    server.start();
    uri = URI.create("https://localhost:" + server.getAddress().getPort() + "/");
  }

  @AfterAll
  static void stopServer() {
    server.stop(0);
  }

  private static int call(TlsSetup tls) throws IOException, InterruptedException {
    HttpClient http =
        HttpClient.newBuilder()
            .sslContext(tls.context())
            .sslParameters(tls.parameters())
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    return http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString())
        .statusCode();
  }

  @Test
  void clientCertificateFromPemFilesIsAccepted() throws Exception {
    TlsSetup tls =
        TlsContextBuilder.create()
            .pem(dir.resolve("client.pem"), dir.resolve("client.key"))
            .trustPem(dir.resolve("ca.pem"))
            .build();
    assertEquals(200, call(tls));
  }

  @Test
  void clientCertificateFromPkcs12IsAccepted() throws Exception {
    TlsSetup tls =
        TlsContextBuilder.create()
            .pkcs12(dir.resolve("client.p12"), PASSWORD)
            .trustPem(dir.resolve("ca.pem"))
            .build();
    assertEquals(200, call(tls));
  }

  @Test
  void connectionWithoutClientCertificateFails() throws Exception {
    TlsSetup tls = TlsContextBuilder.create().trustPem(dir.resolve("ca.pem")).build();
    assertThrows(IOException.class, () -> call(tls));
  }

  @Test
  void serverFromAnotherAuthorityIsNotTrusted() throws Exception {
    Issued otherCa = TestPki.authority("CN=Other CA");
    TlsSetup tls =
        TlsContextBuilder.create()
            .pkcs12(dir.resolve("client.p12"), PASSWORD)
            .trustPem(TestPki.pem(dir.resolve("other-ca.pem"), otherCa.certificate()))
            .build();
    assertThrows(IOException.class, () -> call(tls));
  }

  @Test
  void trustIsRequiredAndProtocolsAreRestricted() throws Exception {
    assertThrows(IllegalStateException.class, () -> TlsContextBuilder.create().build());
    TlsSetup tls = TlsContextBuilder.create().trustPem(dir.resolve("ca.pem")).build();
    assertEquals(List.of("TLSv1.3", "TLSv1.2"), List.of(tls.parameters().getProtocols()));
    assertTrue(tls.parameters().getNeedClientAuth());
  }

  @Test
  void unsupportedKeyFormatGivesAHelpfulMessage() throws Exception {
    Path pkcs1 =
        Files.writeString(
            dir.resolve("rsa.key"),
            "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----\n");
    InvalidKeySpecException e =
        assertThrows(
            InvalidKeySpecException.class,
            () -> TlsContextBuilder.create().pem(dir.resolve("client.pem"), pkcs1));
    assertTrue(e.getMessage().contains("openssl pkcs8"), e.getMessage());
  }

  @Test
  void expiringCertificatesAreReported() throws Exception {
    Issued shortLived = TestPki.leaf("CN=Short", ca, Duration.ofDays(10));
    KeyStore store = KeyStore.getInstance("PKCS12");
    try (var in =
        Files.newInputStream(TestPki.pkcs12(dir.resolve("s.p12"), PASSWORD, shortLived, ca))) {
      store.load(in, PASSWORD);
    }
    List<CertificateExpiry.Expiring> soon =
        CertificateExpiry.within(store, Duration.ofDays(30), Clock.systemUTC());
    assertEquals(1, soon.size(), soon.toString());
    assertTrue(soon.get(0).subject().contains("Short"));
    assertFalse(soon.get(0).expired());
    assertTrue(CertificateExpiry.within(store, Duration.ofDays(1), Clock.systemUTC()).isEmpty());
  }
}
