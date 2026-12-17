package com.khatechlabs.payeematch.protocol.eu.eds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reading the EDS file in its three formats. The sample files are written for these tests; they
 * hold the same three participants in XML, JSON and CSV.
 *
 * @author Navjyot Joshi
 */
class EdsFileLoaderTest {

  private static final String DIR = "/com/khatechlabs/payeematch/protocol/eu/eds/";
  private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");

  private static String resource(String name) throws IOException {
    try (InputStream in = EdsFileLoaderTest.class.getResourceAsStream(DIR + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static EdsFile read(String text, EdsFileLoader.Format format) {
    return EdsFileLoader.read(
        new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), format);
  }

  private static EdsFile sample(EdsFileLoader.Format format) throws IOException {
    String name = "sample." + format.name().toLowerCase(java.util.Locale.ROOT);
    return read(resource(name), format);
  }

  @Test
  void allThreeFormatsGiveTheSameParticipants() throws IOException {
    EdsFile xml = sample(EdsFileLoader.Format.XML);
    EdsFile json = sample(EdsFileLoader.Format.JSON);
    EdsFile csv = sample(EdsFileLoader.Format.CSV);

    assertEquals(3, xml.participants().size());
    assertEquals(xml.participants(), json.participants());
    assertEquals(xml.participants(), csv.participants());
  }

  @Test
  void fileAttributesComeFromXmlAndJsonButNotCsv() throws IOException {
    EdsFile xml = sample(EdsFileLoader.Format.XML);
    assertEquals(LocalDate.of(2026, 3, 4), xml.fileDate().orElseThrow());
    assertEquals(Instant.parse("2026-03-05T00:00:00Z"), xml.effectiveDateTime().orElseThrow());
    assertEquals(xml.fileDate(), sample(EdsFileLoader.Format.JSON).fileDate());
    assertTrue(sample(EdsFileLoader.Format.CSV).fileDate().isEmpty());
  }

  @Test
  void theNansBecomeTheAuthorisations() throws IOException {
    for (EdsFileLoader.Format f : EdsFileLoader.Format.values()) {
      StaticEpcDirectory directory = sample(f).directory();
      VopParticipant alpha = directory.participant(Bic.parse("ALPHDEFFXXX")).orElseThrow();
      assertEquals(Set.of("PSDDE-BAFIN-100001"), alpha.authorisations());
      assertTrue(alpha.hasAuthorisation("psdde-bafin-100001"));
      VopParticipant beta = directory.participant(Bic.parse("BETAFRPPXXX")).orElseThrow();
      assertEquals(Set.of("PSDFR-ACPR-200002", "PSDFR-ACPR-200003"), beta.authorisations());
      assertTrue(directory.hasAuthorisation("PSDIT-BI-300003"));
    }
  }

  @Test
  void rolesOptionsAndDatesAreRead() throws IOException {
    for (EdsFileLoader.Format f : EdsFileLoader.Format.values()) {
      EdsFile file = sample(f);
      VopParticipant alpha = file.participants().get(0);
      assertEquals(Set.of(VopRole.REQUES, VopRole.RESPON), alpha.roles());
      assertTrue(alpha.canRespond());
      assertEquals(LocalDate.of(2025, 2, 1), alpha.readiness().orElseThrow());
      assertTrue(alpha.leaving().isEmpty());
      assertEquals(Set.of("BIC", "LEI"), alpha.identificationSchemes());
      assertEquals(Set.of("BIC", "LEI"), alpha.identificationSchemes(LocalDate.of(2026, 3, 10)));
      assertEquals(Set.of("BIC"), alpha.identificationSchemes(LocalDate.of(2027, 1, 1)));

      VopParticipant beta = file.participants().get(1);
      assertEquals(Set.of(VopRole.REQUES), beta.roles());
      assertFalse(beta.canRespond());
      assertTrue(beta.endpoints().isEmpty());

      VopParticipant gamma = file.participants().get(2);
      assertEquals(LocalDate.of(2026, 6, 30), gamma.leaving().orElseThrow());
    }
  }

  @Test
  void addressesAreRoutedByEnvironmentPriorityAndAccountHoldingBic() throws IOException {
    for (EdsFileLoader.Format f : EdsFileLoader.Format.values()) {
      VopParticipant alpha = sample(f).participants().get(0);
      URI primary = URI.create("https://vop.alpha.example.com/vop/v1/payee-verifications");
      URI backup = URI.create("https://vop-backup.alpha.example.com/vop/v1/payee-verifications");
      URI test = URI.create("https://vop-test.alpha.example.com/vop/v1/payee-verifications");

      assertEquals(
          List.of(primary, backup),
          alpha.addresses(EdsEnvironment.LIVE, 1, NOW, Bic.parse("ALPHDEFFXXX")));
      // The branch BIC is served by the first address only.
      assertEquals(
          List.of(primary), alpha.addresses(EdsEnvironment.LIVE, 1, NOW, Bic.parse("ALPHDEFF100")));
      assertEquals(List.of(test), alpha.addresses(EdsEnvironment.TEST, 1, NOW));
      // A bank the participant does not answer for gets no address.
      assertTrue(alpha.addresses(EdsEnvironment.LIVE, 1, NOW, Bic.parse("GAMMITMMXXX")).isEmpty());
      // The backup record stops at its end time.
      assertEquals(
          List.of(primary),
          alpha.addresses(
              EdsEnvironment.LIVE,
              1,
              Instant.parse("2031-01-01T00:00:00Z"),
              Bic.parse("ALPHDEFFXXX")));
    }
  }

  @Test
  void aBicTheParticipantAnswersForIsFoundInTheDirectory() throws IOException {
    StaticEpcDirectory directory = sample(EdsFileLoader.Format.CSV).directory();
    VopParticipant found = directory.participant(Bic.parse("ALPHDEFF100")).orElseThrow();
    assertEquals(Bic.parse("ALPHDEFFXXX"), found.bic());
  }

  @Test
  void aCommaInsideQuotesStaysInTheNote() throws IOException {
    VopParticipant alpha = sample(EdsFileLoader.Format.CSV).participants().get(0);
    assertEquals(3, alpha.endpoints().size());
  }

  @Test
  void quotedCsvValuesMayHoldQuotesAndLineBreaks() {
    String csv =
        "participantBic,participantName,countryCode,scheme,readinessDate\r\n"
            + "ALPHDEFFXXX,\"Alpha \"\"Bank\"\"\nSE\",DE,VOP,2025-02-01\r\n";
    EdsFile file = read(csv, EdsFileLoader.Format.CSV);
    assertEquals(1, file.participants().size());
  }

  /**
   * The EPC example file is not consistent with itself: the leaving date is blank on some rows of a
   * participant, and one address has a different note on its two rows. A blank cell does not
   * disagree with a filled one, and a note does not tell addresses apart; two different filled
   * values still disagree.
   */
  @Test
  void csvRowsOfOneParticipantMayLeaveCellsBlankButNotDisagree() {
    String head =
        "participantBic,participantName,countryCode,scheme,readinessDate,leavingDate,environment,"
            + "operation,apiUri,apiVersion,priorityNumber,accountHoldingBic,startDateTime,endDateTime,note\n";
    String uri = "L,postVerificationOfPayeeRequests,https://vop.alpha.example.com/p,1,1,";
    String a = "ALPHDEFFXXX,Alpha Bank,DE,VOP,2025-02-01,2025-12-31," + uri;
    String b = "ALPHDEFFXXX,Alpha Bank,DE,VOP,2025-02-01,," + uri;
    EdsFile file =
        read(
            head
                + a
                + "ALPHDEFFXXX,2025-01-01T00:00:00Z,,first note\n"
                + b
                + "ALPHDEFF100,2025-01-01T00:00:00Z,,another note\n",
            EdsFileLoader.Format.CSV);
    VopParticipant alpha = file.participants().get(0);
    assertEquals(LocalDate.of(2025, 12, 31), alpha.leaving().orElseThrow());
    assertEquals(1, alpha.endpoints().size());
    assertEquals(2, alpha.endpoints().get(0).accountHoldingBics().size());

    String other = "ALPHDEFFXXX,Alpha Bank,DE,VOP,2025-02-01,2026-06-30," + uri;
    rejected(
        EdsFileLoader.Format.CSV,
        head
            + a
            + "ALPHDEFFXXX,2025-01-01T00:00:00Z,,\n"
            + other
            + "ALPHDEFF100,2025-01-01T00:00:00Z,,\n");
  }

  @Test
  void csvColumnsMayComeInAnyOrderAndWithAByteOrderMark() {
    String csv =
        "﻿readinessDate,scheme,countryCode,participantName,participantBic\n"
            + "2025-02-01,VOP,DE,Alpha Bank,ALPHDEFFXXX\n";
    EdsFile file = read(csv, EdsFileLoader.Format.CSV);
    assertEquals(Bic.parse("ALPHDEFFXXX"), file.participants().get(0).bic());
  }

  @Test
  void otherOperationsAndUnknownRolesAreSkipped() throws IOException {
    String json =
        resource("sample.json")
            .replace(
                "\"operation\": \"postVerificationOfPayeeRequests\",\n            \"apiUri\": \"https://vop.gamma",
                "\"operation\": \"somethingElse\",\n            \"apiUri\": \"https://vop.gamma")
            .replace("\"code\": \"RESPON\"}]", "\"code\": \"RESPON\"}, {\"code\": \"NEWROL\"}]");
    VopParticipant gamma = read(json, EdsFileLoader.Format.JSON).participants().get(2);
    assertTrue(gamma.endpoints().isEmpty());
    assertEquals(Set.of(VopRole.RESPON), gamma.roles());
  }

  @Test
  void aFileLoadedFromDiskIsRecognisedByItsExtension(@TempDir Path dir) throws IOException {
    for (String name : List.of("sample.xml", "sample.json", "sample.csv")) {
      Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04." + name.substring(name.indexOf('.') + 1));
      Files.writeString(file, resource(name), StandardCharsets.UTF_8);
      assertEquals(3, EdsFileLoader.load(file).participants().size());
    }
    assertThrows(EdsFormatException.class, () -> EdsFileLoader.load(dir.resolve("list.txt")));
  }

  @Test
  void theChecksumFileIsChecked(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.csv");
    Files.writeString(file, resource("sample.csv"), StandardCharsets.UTF_8);
    String digest =
        HexFormat.of()
            .formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(file)));
    Path sums = dir.resolve("sha256sum.txt");

    Files.writeString(sums, digest + "  " + file.getFileName() + "\n");
    EdsFileLoader.verifyChecksum(file, sums);

    Files.writeString(sums, digest.toUpperCase(java.util.Locale.ROOT) + " *" + file.getFileName());
    EdsFileLoader.verifyChecksum(file, sums);

    Files.writeString(sums, "0".repeat(64) + "  " + file.getFileName());
    assertThrows(EdsFormatException.class, () -> EdsFileLoader.verifyChecksum(file, sums));

    Files.writeString(sums, digest + "  another-file.csv");
    assertThrows(EdsFormatException.class, () -> EdsFileLoader.verifyChecksum(file, sums));
  }

  // --- files that break the rules are rejected whole ---

  private static void rejected(EdsFileLoader.Format format, String text) {
    assertThrows(EdsFormatException.class, () -> read(text, format));
  }

  private static void rejectedInAll(String from, String xmlTo, String jsonTo, String csvTo)
      throws IOException {
    rejected(EdsFileLoader.Format.XML, resource("sample.xml").replace(from, xmlTo));
    rejected(EdsFileLoader.Format.JSON, resource("sample.json").replace(from, jsonTo));
    rejected(EdsFileLoader.Format.CSV, resource("sample.csv").replace(from, csvTo));
  }

  @Test
  void aBicOfEightCharactersIsRejected() throws IOException {
    rejectedInAll("ALPHDEFFXXX", "ALPHDEFF", "ALPHDEFF", "ALPHDEFF");
  }

  @Test
  void aMalformedNanIsRejected() throws IOException {
    rejectedInAll("PSDDE-BAFIN-100001", "DE-BAFIN-100001", "DE-BAFIN-100001", "DE-BAFIN-100001");
  }

  @Test
  void anAddressThatIsNotHttpsIsRejected() throws IOException {
    rejectedInAll(
        "https://vop.gamma.example.com",
        "http://vop.gamma.example.com",
        "http://vop.gamma.example.com",
        "http://vop.gamma.example.com");
  }

  @Test
  void anUnknownEnvironmentIsRejected() throws IOException {
    rejected(
        EdsFileLoader.Format.XML,
        resource("sample.xml")
            .replace("<environment>T</environment>", "<environment>X</environment>"));
    rejected(
        EdsFileLoader.Format.JSON,
        resource("sample.json").replace("\"environment\": \"T\"", "\"environment\": \"X\""));
    rejected(EdsFileLoader.Format.CSV, resource("sample.csv").replace(",T,post", ",X,post"));
  }

  @Test
  void aDateThatDoesNotExistIsRejected() throws IOException {
    rejectedInAll("2025-03-01", "2025-02-30", "2025-02-30", "2025-02-30");
  }

  @Test
  void aWrongSchemeOrProductIsRejected() throws IOException {
    rejected(EdsFileLoader.Format.XML, resource("sample.xml").replace("eds-vop-v1", "eds-srtp-v1"));
    rejected(
        EdsFileLoader.Format.JSON, resource("sample.json").replace("eds-vop-v1", "eds-srtp-v1"));
    rejected(
        EdsFileLoader.Format.XML,
        resource("sample.xml").replace("<code>VOP</code>", "<code>SRTP</code>"));
    rejected(EdsFileLoader.Format.CSV, resource("sample.csv").replace(",VOP,", ",SRTP,"));
  }

  @Test
  void aDeltaFileIsRejected() throws IOException {
    rejected(
        EdsFileLoader.Format.XML,
        resource("sample.xml").replace("fileType=\"full\"", "fileType=\"delta\""));
  }

  @Test
  void anAddressWithoutAnAccountHoldingBicIsRejected() throws IOException {
    rejected(
        EdsFileLoader.Format.JSON,
        resource("sample.json")
            .replace("\"accountHoldingBics\": [\"GAMMITMMXXX\"],", "\"accountHoldingBics\": [],"));
  }

  @Test
  void aParticipantListedTwiceIsRejected() throws IOException {
    String csv = resource("sample.csv");
    String gamma = csv.substring(csv.indexOf("GAMMITMMXXX,"));
    // Same BIC, but a different name: the rows of one participant must agree.
    rejected(EdsFileLoader.Format.CSV, csv + gamma.replace("Gamma Banca", "Other Banca"));

    String xml = resource("sample.xml");
    int start = xml.lastIndexOf("<schemeParticipant>");
    int end = xml.indexOf("</schemeParticipant>", start) + "</schemeParticipant>".length();
    String again = xml.substring(start, end);
    rejected(
        EdsFileLoader.Format.XML,
        xml.replace("</schemeParticipants>", again + "</schemeParticipants>"));
  }

  @Test
  void twoParticipantsAnsweringForTheSameBicAreRejectedWhenTheDirectoryIsBuilt()
      throws IOException {
    String json =
        resource("sample.json")
            .replace(
                "\"accountHoldingBics\": [\"GAMMITMMXXX\"]",
                "\"accountHoldingBics\": [\"GAMMITMMXXX\", \"ALPHDEFF100\", \"ZZZZDEFFXXX\"]");
    EdsFile file = read(json, EdsFileLoader.Format.JSON);
    // Alpha lists ALPHDEFF100 as well as Gamma: ambiguous, so no directory.
    assertThrows(EdsFormatException.class, file::directory);
  }

  @Test
  void anXmlFileWithADoctypeIsRefused(@TempDir Path dir) throws IOException {
    Path secret = dir.resolve("secret.txt");
    Files.writeString(secret, "do-not-read");
    String xml =
        "<?xml version=\"1.0\"?><!DOCTYPE schemeParticipants [<!ENTITY x SYSTEM \""
            + secret.toUri()
            + "\">]><schemeParticipants product=\"eds-vop-v1\" fileType=\"full\" "
            + "fileDate=\"2026-03-04\" effectiveDateTime=\"2026-03-05T00:00:00Z\">&x;"
            + "</schemeParticipants>";
    EdsFormatException e =
        assertThrows(EdsFormatException.class, () -> read(xml, EdsFileLoader.Format.XML));
    assertFalse(String.valueOf(e.getMessage()).contains("do-not-read"));
  }

  @Test
  void notWellFormedFilesAreRejected() {
    rejected(EdsFileLoader.Format.XML, "<schemeParticipants>");
    rejected(EdsFileLoader.Format.JSON, "{\"schemeParticipants\": [");
    rejected(EdsFileLoader.Format.JSON, "[]");
    rejected(EdsFileLoader.Format.CSV, "");
    rejected(EdsFileLoader.Format.CSV, "participantBic\nALPHDEFFXXX\n");
    rejected(EdsFileLoader.Format.CSV, "participantBic,participantName\n\"unterminated");
  }

  @Test
  void anErrorNamesTheFieldButNotTheValue() throws IOException {
    EdsFormatException e =
        assertThrows(
            EdsFormatException.class,
            () ->
                read(
                    resource("sample.json").replace("PSDDE-BAFIN-100001", "SECRET-VALUE"),
                    EdsFileLoader.Format.JSON));
    assertTrue(e.getMessage().contains("nan"));
    assertFalse(e.getMessage().contains("SECRET-VALUE"));
  }

  @Test
  void anEmptyListOfParticipantsIsAnEmptyDirectory() {
    String json =
        "{\"product\":\"eds-vop-v1\",\"fileType\":\"full\",\"fileDate\":\"2026-03-04\","
            + "\"effectiveDateTime\":\"2026-03-05T00:00:00Z\",\"schemeParticipants\":[]}";
    EdsFile file = read(json, EdsFileLoader.Format.JSON);
    assertEquals(0, file.directory().size());
  }
}
