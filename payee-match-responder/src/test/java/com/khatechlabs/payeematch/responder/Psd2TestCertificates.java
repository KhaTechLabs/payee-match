package com.khatechlabs.payeematch.responder;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.DERUTF8String;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.qualified.QCStatement;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * Throwaway eIDAS PSD2 certificates for tests.
 *
 * @author Navjyot Joshi
 */
public final class Psd2TestCertificates {

  private static final AtomicLong SERIAL = new AtomicLong(1);

  private Psd2TestCertificates() {}

  /**
   * A self-signed certificate with a PSD2 organizationIdentifier and, if asked, QWAC statements.
   */
  public static X509Certificate create(String organizationIdentifier, boolean qwac)
      throws Exception {
    KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
    g.initialize(2048);
    KeyPair keys = g.generateKeyPair();
    X500Name subject =
        new X500NameBuilder(BCStyle.INSTANCE)
            .addRDN(BCStyle.CN, "Test PSP")
            .addRDN(BCStyle.ORGANIZATION_IDENTIFIER, organizationIdentifier)
            .build();
    Instant now = Instant.now();
    X509v3CertificateBuilder b =
        new JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(SERIAL.getAndIncrement()),
            Date.from(now.minusSeconds(60)),
            Date.from(now.plusSeconds(3600)),
            subject,
            keys.getPublic());
    if (qwac) {
      ASN1EncodableVector all = new ASN1EncodableVector();
      all.add(new QCStatement(new ASN1ObjectIdentifier("0.4.0.1862.1.1")));
      all.add(
          new QCStatement(
              new ASN1ObjectIdentifier("0.4.0.1862.1.6"),
              new DERSequence(new ASN1ObjectIdentifier("0.4.0.1862.1.6.3"))));
      all.add(
          new QCStatement(
              new ASN1ObjectIdentifier("0.4.0.19495.2"),
              new DERSequence(
                  new ASN1Encodable[] {
                    new DERSequence(
                        new DERSequence(
                            new ASN1Encodable[] {
                              new ASN1ObjectIdentifier("0.4.0.19495.1.1"),
                              new DERUTF8String("PSP_AS")
                            })),
                    new DERUTF8String("Authority"),
                    new DERUTF8String("XX-NCA")
                  })));
      b.addExtension(new ASN1ObjectIdentifier("1.3.6.1.5.5.7.1.3"), false, new DERSequence(all));
    }
    return new JcaX509CertificateConverter()
        .getCertificate(
            b.build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
  }
}
