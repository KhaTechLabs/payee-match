package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.security.MessageSigning;
import com.khatechlabs.payeematch.security.jws.DetachedJwsSigner;
import com.khatechlabs.payeematch.security.jws.DetachedJwsVerifier;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.khatechlabs.payeematch.security.tls.TlsContextBuilder;
import com.khatechlabs.payeematch.security.tls.TlsSetup;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * Throwaway keys and certificates for one sandbox run: a certificate authority, the sandbox's
 * server certificate, a client certificate for the requester, and message signing keys for both
 * sides. All keys are P-256 and live only in memory unless written out with {@link #writeTo}.
 *
 * <p>Never use these keys or certificates outside tests.
 *
 * @author Navjyot Joshi
 */
public final class SandboxPki {

  /** Client id and certificate subject of the requester. */
  public static final String CLIENT_ID = "sandbox-requester";

  /** Key id of the requester's message signing key. */
  public static final String REQUESTER_KID = "sandbox-requester";

  /**
   * PSD2 identifier in the requester's client certificate, listed with {@link
   * SandboxEuScenarios#REQUESTER_BIC} in the sandbox's EPC directory. Country {@code XX} is not a
   * real one.
   */
  public static final String REQUESTER_AUTHORISATION = "PSDXX-SBX-REQUESTER";

  /** Key id of the sandbox's message signing key. */
  public static final String RESPONDER_KID = "sandbox-responder";

  private static final Duration VALIDITY = Duration.ofDays(30);

  private final KeyPair caKeys;
  private final X509Certificate ca;
  private final KeyPair serverKeys;
  private final X509Certificate server;
  private final KeyPair clientKeys;
  private final X509Certificate client;
  private final KeyPair requesterSigning;
  private final KeyPair responderSigning;

  private SandboxPki(List<String> serverNames) throws GeneralSecurityException {
    SecureRandom random = new SecureRandom();
    caKeys = ec(random);
    ca =
        certificate(
            "CN=Payee Match Sandbox CA",
            caKeys,
            "CN=Payee Match Sandbox CA",
            caKeys,
            random,
            null,
            true);
    serverKeys = ec(random);
    server =
        certificate(
            "CN=payee-match-sandbox",
            serverKeys,
            "CN=Payee Match Sandbox CA",
            caKeys,
            random,
            serverNames,
            false);
    clientKeys = ec(random);
    client =
        certificate(
            "CN=" + CLIENT_ID + ",2.5.4.97=" + REQUESTER_AUTHORISATION,
            clientKeys,
            "CN=Payee Match Sandbox CA",
            caKeys,
            random,
            null,
            false);
    requesterSigning = ec(random);
    responderSigning = ec(random);
  }

  /**
   * New keys and certificates. The server certificate is valid for {@code localhost}, {@code
   * 127.0.0.1} and any {@code extraServerNames} (host names or IP addresses), for example the name
   * of a Docker container.
   */
  public static SandboxPki generate(String... extraServerNames) {
    Set<String> names = new LinkedHashSet<>(List.of("localhost", "127.0.0.1"));
    for (String n : extraServerNames) {
      if (n != null && !n.isBlank()) {
        names.add(n.strip());
      }
    }
    try {
      return new SandboxPki(new ArrayList<>(names));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Sandbox keys could not be created", e);
    }
  }

  /** The certificate authority that issued the server and client certificates. */
  public X509Certificate caCertificate() {
    return ca;
  }

  /** The sandbox's server certificate. */
  public X509Certificate serverCertificate() {
    return server;
  }

  /**
   * The requester's client certificate, subject {@code CN=sandbox-requester} with the PSD2
   * identifier {@link #REQUESTER_AUTHORISATION} as its organizationIdentifier, as in an eIDAS
   * certificate.
   */
  public X509Certificate clientCertificate() {
    return client;
  }

  /** The requester's message signing keys (key id {@link #REQUESTER_KID}). */
  public KeyPair requesterSigningKeys() {
    return requesterSigning;
  }

  /** The sandbox's message signing keys (key id {@link #RESPONDER_KID}). */
  public KeyPair responderSigningKeys() {
    return responderSigning;
  }

  /** TLS for a requester: presents the client certificate and trusts only the sandbox CA. */
  public TlsSetup clientTls() {
    try {
      return TlsContextBuilder.create()
          .keyStore(keyStore(clientKeys, client), password())
          .trustStore(trustStore())
          .build();
    } catch (GeneralSecurityException | IOException e) {
      throw new IllegalStateException("Client TLS could not be set up", e);
    }
  }

  /**
   * Message signing for a requester: signs with the requester key and accepts answers signed with
   * the sandbox key.
   */
  public MessageSigning requesterSigning() {
    return MessageSigning.detachedJws(
        DetachedJwsSigner.builder(requesterSigning.getPrivate(), JwsAlgorithm.ES256, REQUESTER_KID)
            .build(),
        DetachedJwsVerifier.builder(
                kid ->
                    RESPONDER_KID.equals(kid)
                        ? Optional.of(responderSigning.getPublic())
                        : Optional.empty())
            .build());
  }

  /**
   * Writes the files a requester outside the JVM needs into {@code dir}: {@code ca.crt}, {@code
   * client.crt}, {@code client.key}, {@code requester-signing.key}, {@code responder-signing.pub}
   * and {@code server.crt}. Private keys are PKCS#8 PEM.
   */
  public void writeTo(Path dir) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("ca.crt"), pem("CERTIFICATE", encoded(ca)));
    Files.writeString(dir.resolve("server.crt"), pem("CERTIFICATE", encoded(server)));
    Files.writeString(dir.resolve("client.crt"), pem("CERTIFICATE", encoded(client)));
    Files.writeString(
        dir.resolve("client.key"), pem("PRIVATE KEY", clientKeys.getPrivate().getEncoded()));
    Files.writeString(
        dir.resolve("requester-signing.key"),
        pem("PRIVATE KEY", requesterSigning.getPrivate().getEncoded()));
    Files.writeString(
        dir.resolve("responder-signing.pub"),
        pem("PUBLIC KEY", responderSigning.getPublic().getEncoded()));
  }

  /** TLS for the sandbox server; demands a client certificate when {@code mutual}. */
  TlsSetup serverTls(boolean mutual) {
    try {
      return TlsContextBuilder.create()
          .keyStore(keyStore(serverKeys, server), password())
          .trustStore(trustStore())
          .requireClientCertificate(mutual)
          .build();
    } catch (GeneralSecurityException | IOException e) {
      throw new IllegalStateException("Server TLS could not be set up", e);
    }
  }

  static String pem(String type, byte[] der) {
    return "-----BEGIN "
        + type
        + "-----\n"
        + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
        + "\n-----END "
        + type
        + "-----\n";
  }

  private static byte[] encoded(X509Certificate c) {
    try {
      return c.getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static char[] password() {
    return "sandbox".toCharArray();
  }

  private KeyStore keyStore(KeyPair keys, X509Certificate cert)
      throws GeneralSecurityException, IOException {
    KeyStore ks = KeyStore.getInstance("PKCS12");
    ks.load(null, null);
    ks.setKeyEntry("key", keys.getPrivate(), password(), new Certificate[] {cert, ca});
    return ks;
  }

  private KeyStore trustStore() throws GeneralSecurityException, IOException {
    KeyStore ks = KeyStore.getInstance("PKCS12");
    ks.load(null, null);
    ks.setCertificateEntry("ca", ca);
    return ks;
  }

  private static KeyPair ec(SecureRandom random) throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"), random);
    return g.generateKeyPair();
  }

  private static X509Certificate certificate(
      String subject,
      KeyPair subjectKeys,
      String issuer,
      KeyPair issuerKeys,
      SecureRandom random,
      List<String> serverNames,
      boolean authority)
      throws GeneralSecurityException {
    Instant now = Instant.now().minus(Duration.ofMinutes(5));
    X509v3CertificateBuilder b =
        new JcaX509v3CertificateBuilder(
            new X500Name(issuer),
            new BigInteger(64, random).abs().add(BigInteger.ONE),
            Date.from(now),
            Date.from(now.plus(VALIDITY)),
            new X500Name(subject),
            subjectKeys.getPublic());
    try {
      b.addExtension(Extension.basicConstraints, true, new BasicConstraints(authority));
      b.addExtension(
          Extension.keyUsage,
          true,
          new KeyUsage(
              authority
                  ? KeyUsage.keyCertSign | KeyUsage.cRLSign
                  : KeyUsage.digitalSignature | KeyUsage.keyAgreement));
      if (!authority) {
        // As the QWAC profile has it: a client certificate for client authentication, a server
        // certificate for server authentication.
        b.addExtension(
            Extension.extendedKeyUsage,
            false,
            new ExtendedKeyUsage(
                serverNames != null
                    ? KeyPurposeId.id_kp_serverAuth
                    : KeyPurposeId.id_kp_clientAuth));
      }
      if (serverNames != null) {
        List<GeneralName> names = new ArrayList<>();
        for (String n : serverNames) {
          names.add(
              new GeneralName(isIpAddress(n) ? GeneralName.iPAddress : GeneralName.dNSName, n));
        }
        b.addExtension(
            Extension.subjectAlternativeName,
            false,
            new GeneralNames(names.toArray(new GeneralName[0])));
      }
      return new JcaX509CertificateConverter()
          .getCertificate(
              b.build(
                  new JcaContentSignerBuilder("SHA256withECDSA").build(issuerKeys.getPrivate())));
    } catch (IOException | OperatorCreationException e) {
      throw new GeneralSecurityException(e);
    }
  }

  private static boolean isIpAddress(String name) {
    return name.matches("\\d{1,3}(\\.\\d{1,3}){3}") || name.contains(":");
  }
}
