package com.khatechlabs.payeematch.responder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopErrorCode;
import com.khatechlabs.payeematch.protocol.eu.VopException;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import java.net.URI;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
    requesterQwac = Psd2TestCertificates.create("PSDFR-ACPR-30004", true);
    requesterPlain = Psd2TestCertificates.create("PSDFR-ACPR-30004", false);
    otherQwac = Psd2TestCertificates.create("PSDDE-BAFIN-100005", true);
    unknownQwac = Psd2TestCertificates.create("PSDIT-BDI-99999", true);
    notPsd2 = Psd2TestCertificates.create("VATFR-12345678901", true);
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

  @Test
  void aParticipantWithoutTheRequestingRoleOrOutsideItsDatesIsInvalid() {
    Bic bank = new Bic("RESPFRPPXXX");
    EpcClientCheck check =
        new EpcClientCheck(
            StaticEpcDirectory.of(
                List.of(
                    new VopParticipant(
                        bank,
                        Set.of("PSDFR-ACPR-30004"),
                        List.of(),
                        java.util.Map.of(),
                        Set.of(VopRole.RESPON),
                        Set.of(),
                        Optional.empty(),
                        Optional.empty()))),
            false);
    VopException e =
        assertThrows(VopException.class, () -> check.check(Optional.of(requesterQwac), bank));
    assertEquals(VopErrorCode.CLIENT_INVALID, e.code());

    EpcClientCheck notYet =
        new EpcClientCheck(
            StaticEpcDirectory.of(
                List.of(
                    new VopParticipant(
                        bank,
                        Set.of("PSDFR-ACPR-30004"),
                        List.of(),
                        java.util.Map.of(),
                        Set.of(),
                        Set.of(),
                        Optional.of(java.time.LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1)),
                        Optional.empty()))),
            false);
    assertThrows(VopException.class, () -> notYet.check(Optional.of(requesterQwac), bank));
  }
}
