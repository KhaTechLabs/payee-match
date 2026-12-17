package com.khatechlabs.payeematch.security.eidas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.security.TestPki;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Reading the PSP identifier and qualified statements of eIDAS certificates for PSD2.
 *
 * @author Navjyot Joshi
 */
class Psd2CertificateTest {

  @Test
  void readsTheIdentifierRolesAndAuthority() throws Exception {
    TestPki.Issued ca = TestPki.authority("CN=Test QTSP");
    TestPki.Issued psp =
        TestPki.psd2(ca, "PSDDE-BAFIN-123456", true, Psd2Role.PSP_AS.oid(), Psd2Role.PSP_PI.oid());
    Psd2Certificate c = Psd2Certificate.from(psp.certificate()).orElseThrow();
    assertEquals(new Psd2Identifier("DE", "BAFIN", "123456"), c.identifier());
    assertEquals(Set.of(Psd2Role.PSP_AS, Psd2Role.PSP_PI), c.roles());
    assertEquals(Optional.of("Federal Financial Supervisory Authority"), c.authorityName());
    assertEquals(Optional.of("DE-BAFIN"), c.authorityId());
    assertTrue(c.isQwac());
  }

  @Test
  void aCertificateWithoutStatementsHasNoRolesAndIsNotAQwac() throws Exception {
    TestPki.Issued ca = TestPki.authority("CN=Test QTSP");
    Psd2Certificate c =
        Psd2Certificate.from(TestPki.psd2(ca, "PSDFR-ACPR-17518", false).certificate())
            .orElseThrow();
    assertEquals("PSDFR-ACPR-17518", c.identifier().toString());
    assertTrue(c.roles().isEmpty());
    assertFalse(c.qualified());
    assertFalse(c.isQwac());
  }

  @Test
  void aCertificateWithoutAPsd2IdentifierIsNotRead() throws Exception {
    TestPki.Issued ca = TestPki.authority("CN=Test QTSP");
    assertTrue(Psd2Certificate.from(ca.certificate()).isEmpty());
    assertTrue(
        Psd2Certificate.from(TestPki.psd2(ca, "VATDE-123456789", true).certificate()).isEmpty());
  }

  @Test
  void malformedDerOnlyEverFailsAsInvalidInput() throws Exception {
    java.util.Random random = new java.util.Random(7);
    byte[] real = TestPki.authority("CN=Test QTSP").certificate().getEncoded();
    for (int i = 0; i < 20_000; i++) {
      byte[] input;
      if (i % 2 == 0) {
        input = new byte[random.nextInt(40)];
        random.nextBytes(input);
      } else {
        input = java.util.Arrays.copyOf(real, random.nextInt(real.length));
        if (input.length > 0) {
          input[random.nextInt(input.length)] = (byte) random.nextInt(256);
        }
      }
      try {
        walk(Der.parse(input), 0);
      } catch (IllegalArgumentException expected) {
        // Malformed input is reported this way and no other.
      }
    }
  }

  private static void walk(Der.Element e, int depth) {
    if (depth > 20) {
      return;
    }
    e.string();
    if ((e.tag() & 0x20) != 0) {
      for (Der.Element child : e.children()) {
        walk(child, depth + 1);
      }
    } else if (e.tag() == Der.OID) {
      e.oid();
    }
  }

  @Test
  void parsesIdentifiers() {
    assertEquals(
        Optional.of(new Psd2Identifier("NL", "DNB", "R123456-01")),
        Psd2Identifier.parse("PSDNL-DNB-R123456-01"));
    assertEquals(
        "PSDBE-NBB-0403.227.515",
        Psd2Identifier.parse("psdbe-nbb-0403.227.515").orElseThrow().toString());
    for (String bad :
        new String[] {
          "",
          "PSD",
          "PSDDE-BAFIN",
          "PSDDE-BAFIN-",
          "PSDDEBAFIN-1",
          "PSDD1-BAFIN-1",
          "PSDDE-B-1",
          "PSDDE-TOOLONGNAME-1",
          "NTRDE-HRB-1"
        }) {
      assertTrue(Psd2Identifier.parse(bad).isEmpty(), bad);
    }
  }
}
