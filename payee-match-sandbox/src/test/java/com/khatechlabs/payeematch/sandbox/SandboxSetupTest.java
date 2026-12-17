package com.khatechlabs.payeematch.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.protocol.AccountStatus;
import com.khatechlabs.payeematch.protocol.CheckOutcome;
import com.khatechlabs.payeematch.protocol.PayeeCheckRequest;
import com.khatechlabs.payeematch.protocol.uk.AccountLookup;
import com.khatechlabs.payeematch.protocol.uk.UkAccount;
import com.khatechlabs.payeematch.requester.AuthorizationProvider;
import com.khatechlabs.payeematch.requester.UkCopClient;
import com.khatechlabs.payeematch.requester.VerificationFailure;
import com.khatechlabs.payeematch.requester.VerificationResult;
import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.oauth.ClientAssertion;
import com.khatechlabs.payeematch.security.oauth.ClientCredentialsTokenProvider;
import com.khatechlabs.payeematch.security.tls.TlsContextBuilder;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Accounts, CSV, other transports, and a requester set up only from the files the sandbox writes.
 *
 * @author Navjyot Joshi
 */
class SandboxSetupTest {

  @Test
  void theClientCertificateIsForClientAuthenticationAndTheServerOneForServerAuthentication()
      throws Exception {
    // The EPC API security framework asks for a PSD2 certificate with client-authentication usage
    // on the requester side and a server-authentication certificate on the responder side.
    SandboxPki pki = SandboxPki.generate();
    assertEquals(List.of("1.3.6.1.5.5.7.3.2"), pki.clientCertificate().getExtendedKeyUsage());
    assertEquals(List.of("1.3.6.1.5.5.7.3.1"), pki.serverCertificate().getExtendedKeyUsage());
  }

  @Test
  void standardAccountsAreTheSameOnEveryRun() throws Exception {
    SandboxAccounts a = SandboxAccounts.standard();
    StringWriter first = new StringWriter();
    StringWriter second = new StringWriter();
    a.writeCsv(first);
    SandboxAccounts.standard().writeCsv(second);
    assertEquals(first.toString(), second.toString());
    assertTrue(a.size() >= 290 && a.size() <= 310, "size " + a.size());
  }

  @Test
  void standardAccountsCoverEveryKind() {
    Map<String, Long> notes =
        SandboxAccounts.standard().all().stream()
            .collect(Collectors.groupingBy(SandboxAccount::note, Collectors.counting()));
    for (String kind :
        new String[] {
          "personal",
          "joint",
          "business",
          "sole trader with trading name",
          "opted out",
          "closed",
          "switched"
        }) {
      assertTrue(notes.getOrDefault(kind, 0L) >= 2, kind + " " + notes);
    }
  }

  @Test
  void csvRoundTripKeepsEveryField() throws Exception {
    SandboxAccounts a = SandboxAccounts.standard();
    StringWriter out = new StringWriter();
    a.writeCsv(out);
    SandboxAccounts back = SandboxAccounts.fromCsv(new StringReader(out.toString()));
    assertEquals(a.all(), back.all());
  }

  @Test
  void csvWithQuotesCommentsAndErrors() throws Exception {
    String csv =
        "# my accounts\n"
            + "\n"
            + "112233,12121212,,\"Smith, Jones & Co\",business,active,\"S&J \"\"Quick\"\" Fix\","
            + ",\n";
    SandboxAccounts a = SandboxAccounts.fromCsv(new StringReader(csv));
    SandboxAccount only = a.all().get(0);
    assertEquals("Smith, Jones & Co", only.holder().name());
    assertEquals(java.util.List.of("S&J \"Quick\" Fix"), only.holder().tradingNames());

    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                SandboxAccounts.fromCsv(
                    new StringReader("112233,12121212,,Ann,personal,frozen\n")));
    assertTrue(e.getMessage().startsWith("line 1: unknown status"), e.getMessage());
  }

  @Test
  void lookupFollowsTheAccountState() {
    SandboxAccounts a = SandboxAccounts.standard();
    assertInstanceOf(AccountLookup.Found.class, a.lookup(SandboxScenarios.PERSONAL));
    assertInstanceOf(AccountLookup.NotFound.class, a.lookup(SandboxScenarios.UNKNOWN));
    assertInstanceOf(
        AccountLookup.SortCodeNotServed.class,
        a.lookup(new UkAccount(SandboxScenarios.NOT_SERVED, "12345678", Optional.empty())));
    assertInstanceOf(
        AccountLookup.Found.class,
        a.lookup(
            new UkAccount(
                SandboxScenarios.BUILDING_SOCIETY, "20000001", Optional.of("abc/123 456"))));
    AccountLookup.Found closed = (AccountLookup.Found) a.lookup(SandboxScenarios.CLOSED);
    assertEquals(AccountStatus.CLOSED, closed.account().status());
  }

  @Test
  void plainHttpWithoutSigningForQuickExperiments() throws Exception {
    try (PayeeMatchSandbox sandbox =
        PayeeMatchSandbox.builder()
            .transport(PayeeMatchSandbox.Transport.PLAIN_HTTP)
            .signing(false)
            .start()) {
      assertEquals("http", sandbox.checkUri().getScheme());
      HttpResponse<String> r =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(sandbox.checkUri())
                      .header("Content-Type", "application/json")
                      .POST(
                          HttpRequest.BodyPublishers.ofString(
                              "{\"sortCode\":\"11-22-33\",\"accountNumber\":\"10000001\","
                                  + "\"name\":\"Jonathon Smith\",\"accountType\":\"PERSONAL\"}"))
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(200, r.statusCode());
      assertEquals(
          "{\"outcome\":\"CLOSE_MATCH\",\"reasonCode\":\"MBAM\",\"accountName\":\"Jonathan Smith\"}",
          r.body());
    }
  }

  @Test
  void serverTlsWithoutClientCertificate() {
    try (PayeeMatchSandbox sandbox =
            PayeeMatchSandbox.builder().transport(PayeeMatchSandbox.Transport.TLS).start();
        UkCopClient client = sandbox.newClient()) {
      VerificationResult r =
          client.verify(
              new PayeeCheckRequest(
                  SandboxScenarios.BUSINESS, "Acme Trading Ltd", AccountType.BUSINESS));
      assertEquals(CheckOutcome.MATCH, r.outcome());
    }
  }

  @Test
  void randomFaultsAndLatency() {
    try (PayeeMatchSandbox sandbox =
            PayeeMatchSandbox.builder()
                .randomFault(1.0, Fault.status(500))
                .latency(Duration.ofMillis(50), Duration.ofMillis(100))
                .start();
        UkCopClient client =
            sandbox.clientBuilder(SandboxFormat.clientCodec()).maxAttempts(1).build()) {
      VerificationResult r =
          client.verify(
              new PayeeCheckRequest(
                  SandboxScenarios.PERSONAL, "Jonathan Smith", AccountType.PERSONAL));
      assertEquals(Optional.of(VerificationFailure.RESPONDER_ERROR), r.failure());
      assertTrue(r.elapsed().compareTo(Duration.ofMillis(50)) >= 0);
      assertEquals(1, sandbox.requestCount());
    }
  }

  @Test
  void noStandardFaultsMakesFaultAccountsOrdinary() {
    try (PayeeMatchSandbox sandbox = PayeeMatchSandbox.builder().noStandardFaults().start();
        UkCopClient client = sandbox.newClient()) {
      VerificationResult r =
          client.verify(
              new PayeeCheckRequest(
                  SandboxScenarios.FAULT_SERVER_ERROR, "Fault Account", AccountType.PERSONAL));
      assertEquals(CheckOutcome.MATCH, r.outcome());
    }
  }

  /** What a requester in another process or a container does: it only has the written files. */
  @Test
  void requesterSetUpFromTheWrittenFiles(@TempDir Path dir) throws Exception {
    try (PayeeMatchSandbox sandbox = PayeeMatchSandbox.builder().start()) {
      Main.write(sandbox, dir);

      Properties props = new Properties();
      try (var in = Files.newBufferedReader(dir.resolve("sandbox.properties"))) {
        props.load(in);
      }
      TlsSetup tls =
          TlsContextBuilder.create()
              .pem(dir.resolve("client.crt"), dir.resolve("client.key"))
              .trustPem(dir.resolve("ca.crt"))
              .build();
      HttpClient http =
          HttpClient.newBuilder().sslContext(tls.context()).sslParameters(tls.parameters()).build();
      PrivateKey signingKey = privateKey(dir.resolve("requester-signing.key"));
      PublicKey responderKey = publicKey(dir.resolve("responder-signing.pub"));
      String kid = props.getProperty("requester.kid");
      URI tokenUri = URI.create(props.getProperty("token.uri"));
      ClientAssertion assertion =
          new ClientAssertion(
              signingKey,
              JwsAlgorithm.ES256,
              kid,
              props.getProperty("client.id"),
              tokenUri.toString(),
              Duration.ofMinutes(1),
              Clock.systemUTC());
      ClientCredentialsTokenProvider tokens =
          ClientCredentialsTokenProvider.builder(tokenUri, assertion, http).build();

      try (UkCopClient client =
          UkCopClient.builder(http, sandbox.directory(), SandboxFormat.clientCodec())
              .authorization(AuthorizationProvider.clientCredentials(p -> tokens))
              .messageSigning(
                  MessageSigning.detachedJws(
                      DetachedJwsSigner.builder(signingKey, JwsAlgorithm.ES256, kid).build(),
                      DetachedJwsVerifier.builder(
                              k ->
                                  k.equals(props.getProperty("responder.kid"))
                                      ? Optional.of(responderKey)
                                      : Optional.empty())
                          .build()))
              .build()) {
        VerificationResult r =
            client.verify(
                new PayeeCheckRequest(
                    SandboxScenarios.TRADING_AS, "Priya Patel", AccountType.BUSINESS));
        assertEquals(CheckOutcome.MATCH, r.outcome());
      }
      String csv = Files.readString(dir.resolve("accounts.csv"));
      assertTrue(csv.startsWith(SandboxAccounts.CSV_HEADER));
      assertTrue(csv.contains("10000004,,Priya Patel,BUSINESS,ACTIVE,Patel Plumbing"), csv);
    }
  }

  private static byte[] der(Path pem) throws Exception {
    String text = Files.readString(pem).replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
    return Base64.getDecoder().decode(text);
  }

  private static PrivateKey privateKey(Path pem) throws Exception {
    return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der(pem)));
  }

  private static PublicKey publicKey(Path pem) throws Exception {
    return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der(pem)));
  }
}
