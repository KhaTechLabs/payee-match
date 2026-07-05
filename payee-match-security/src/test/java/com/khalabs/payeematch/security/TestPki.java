package com.khalabs.payeematch.security;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * Throwaway keys and certificates for tests. Nothing here is used outside tests.
 *
 * @author Navjyot Joshi
 */
public final class TestPki {

  private static final AtomicLong SERIAL = new AtomicLong(1);

  /** A key pair and the certificate that binds it. */
  public record Issued(KeyPair keys, X509Certificate certificate) {}

  private TestPki() {}

  /** A 2048-bit RSA key pair. */
  public static KeyPair rsa() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
    g.initialize(2048);
    return g.generateKeyPair();
  }

  /** A P-256 key pair. */
  public static KeyPair ec() throws GeneralSecurityException {
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    return g.generateKeyPair();
  }

  /** A self-signed certificate authority. */
  public static Issued authority(String name) throws GeneralSecurityException {
    KeyPair keys = rsa();
    return new Issued(keys, certificate(name, keys, name, keys, Duration.ofDays(365), true, null));
  }

  /** A leaf certificate for {@code localhost}, issued by {@code ca}. */
  public static Issued leaf(String name, Issued ca, Duration validity)
      throws GeneralSecurityException {
    KeyPair keys = rsa();
    String issuer = ca.certificate().getSubjectX500Principal().getName();
    return new Issued(
        keys, certificate(name, keys, issuer, ca.keys(), validity, false, "localhost"));
  }

  private static X509Certificate certificate(
      String subject,
      KeyPair subjectKeys,
      String issuer,
      KeyPair issuerKeys,
      Duration validity,
      boolean ca,
      String dnsName)
      throws GeneralSecurityException {
    Instant now = Instant.now().minusSeconds(60);
    X509v3CertificateBuilder b =
        new JcaX509v3CertificateBuilder(
            new X500Name(issuer),
            BigInteger.valueOf(SERIAL.getAndIncrement()),
            Date.from(now),
            Date.from(now.plus(validity)),
            new X500Name(subject),
            subjectKeys.getPublic());
    try {
      b.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
      if (dnsName != null) {
        b.addExtension(
            Extension.subjectAlternativeName,
            false,
            new GeneralNames(new GeneralName(GeneralName.dNSName, dnsName)));
      }
      ContentSigner signer =
          new JcaContentSignerBuilder("SHA256withRSA").build(issuerKeys.getPrivate());
      return new JcaX509CertificateConverter().getCertificate(b.build(signer));
    } catch (IOException | OperatorCreationException e) {
      throw new GeneralSecurityException(e);
    }
  }

  /** Writes certificates as PEM. */
  public static Path pem(Path file, X509Certificate... certificates)
      throws IOException, GeneralSecurityException {
    StringBuilder sb = new StringBuilder();
    for (X509Certificate c : certificates) {
      sb.append(block("CERTIFICATE", c.getEncoded()));
    }
    return Files.writeString(file, sb.toString(), StandardCharsets.US_ASCII);
  }

  /** Writes an unencrypted PKCS#8 private key as PEM. */
  public static Path pemKey(Path file, KeyPair keys) throws IOException {
    return Files.writeString(
        file, block("PRIVATE KEY", keys.getPrivate().getEncoded()), StandardCharsets.US_ASCII);
  }

  /** Writes a PKCS#12 file holding the key and its chain. */
  public static Path pkcs12(Path file, char[] password, Issued leaf, Issued ca)
      throws IOException, GeneralSecurityException {
    KeyStore store = KeyStore.getInstance("PKCS12");
    store.load(null, null);
    store.setKeyEntry(
        "key",
        leaf.keys().getPrivate(),
        password,
        new Certificate[] {leaf.certificate(), ca.certificate()});
    try (OutputStream out = Files.newOutputStream(file)) {
      store.store(out, password);
    }
    return file;
  }

  private static String block(String type, byte[] der) {
    return "-----BEGIN "
        + type
        + "-----\n"
        + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
        + "\n-----END "
        + type
        + "-----\n";
  }

  /** A clock tests can move. */
  public static final class MutableClock extends Clock {
    private volatile Instant now;

    /** Starts at {@code start}. */
    public MutableClock(Instant start) {
      this.now = start;
    }

    /** Moves the clock forward. */
    public void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }
}
