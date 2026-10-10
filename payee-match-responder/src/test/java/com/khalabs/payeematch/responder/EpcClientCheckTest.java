package com.khalabs.payeematch.responder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khalabs.payeematch.protocol.eu.Bic;
import com.khalabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khalabs.payeematch.protocol.eu.VopErrorCode;
import com.khalabs.payeematch.protocol.eu.VopException;
import com.khalabs.payeematch.protocol.eu.VopParticipant;
import java.math.BigInteger;
import java.net.URI;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The BIC and certificate check of the EU responder against the EPC Directory Service.
 *
 * @author Navjyot Joshi
 */
class EpcClientCheckTest {

  private static final Bic REQUESTER = new Bic("BNPAFRPPXXX");
  private static final Bic OTHER = new Bic("COBADEFFXXX");
  private static final StaticEpcDirectory DIRECTORY =
      StaticEpcDirectory.of(
          List.of(
              new VopParticipant(
                  REQUESTER,
                  Set.of("PSDFR-ACPR-30004"),
                  Optional.of(URI.create("https://vop.example.fr")),
                  Set.of()),
              new VopParticipant(
                  OTHER,
                  Set.of("psdde-bafin-100005"),
                  Optional.of(URI.create("https://vop.example.de")),
                  Set.of("LEI"))));
  private static final EpcClientCheck CHECK = new EpcClientCheck(DIRECTORY, false);

  private static X509Certificate requesterQwac;
  private static X509Certificate requesterPlain;
  private static X509Certificate otherQwac;
  private static X509Certificate unknownQwac;
  private static X509Certificate notPsd2;

  @BeforeAll
  static void certificates() throws Exception {
    requesterQwac = certificate("PSDFR-ACPR-30004", true);
    requesterPlain = certificate("PSDFR-ACPR-30004", false);
    otherQwac = certificate("PSDDE-BAFIN-100005", true);
    unknownQwac = certificate("PSDIT-BDI-99999", true);
    notPsd2 = certificate("VATFR-12345678901", true);
  }

  @Test
  void aListedPairIsAllowed() {
    assertEquals(REQUESTER, CHECK.check(Optional.of(requesterQwac), REQUESTER).bic());
    assertEquals(
        REQUESTER,
        CHECK.check(Optional.of(requesterQwac), new Bic("BNPAFRPP")).bic(),
        "an 8-character BIC is the same participant");
    assertEquals(REQUESTER, CHECK.check(Optional.of(requesterPlain), REQUESTER).bic());
  }

  @Test
  void anotherParticipantsCertificateIsInconsistent() {
    assertError(VopErrorCode.CLIENT_INCONSISTENT, otherQwac, REQUESTER);
    assertError(VopErrorCode.CLIENT_INCONSISTENT, unknownQwac, REQUESTER);
    assertError(VopErrorCode.CLIENT_INCONSISTENT, requesterQwac, new Bic("UNKNFRPPXXX"));
  }

  @Test
  void anUnknownRequesterOrCertificateIsInvalid() {
    assertError(VopErrorCode.CLIENT_INVALID, unknownQwac, new Bic("UNKNITMMXXX"));
    assertError(VopErrorCode.CLIENT_INVALID, notPsd2, REQUESTER);
    VopException none =
        assertThrows(VopException.class, () -> CHECK.check(Optional.empty(), REQUESTER));
    assertEquals(VopErrorCode.CLIENT_INVALID, none.code());
    assertEquals(401, none.toProblemBody().status());
  }

  @Test
  void aQwacCanBeRequired() {
    EpcClientCheck strict = new EpcClientCheck(DIRECTORY, true);
    assertEquals(REQUESTER, strict.check(Optional.of(requesterQwac), REQUESTER).bic());
    VopException e =
        assertThrows(
            VopException.class, () -> strict.check(Optional.of(requesterPlain), REQUESTER));
    assertEquals(VopErrorCode.CLIENT_INVALID, e.code());
  }

  private static void assertError(VopErrorCode code, X509Certificate cert, Bic bic) {
    VopException e = assertThrows(VopException.class, () -> CHECK.check(Optional.of(cert), bic));
    assertEquals(code, e.code(), e.getMessage());
  }

  /**
   * A self-signed certificate with a PSD2 organizationIdentifier and, if asked, QWAC statements.
   */
  private static X509Certificate certificate(String organizationIdentifier, boolean qwac)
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
            BigInteger.valueOf(now.toEpochMilli()),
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
