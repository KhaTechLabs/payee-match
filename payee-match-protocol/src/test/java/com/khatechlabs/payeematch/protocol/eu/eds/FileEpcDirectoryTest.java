package com.khatechlabs.payeematch.protocol.eu.eds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The directory over an EDS file that is replaced on disk.
 *
 * @author Navjyot Joshi
 */
class FileEpcDirectoryTest {

  private static String sample() throws IOException {
    try (InputStream in =
        FileEpcDirectoryTest.class.getResourceAsStream(
            "/com/khatechlabs/payeematch/protocol/eu/eds/sample.xml")) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static void write(Path file, String text, int second) throws IOException {
    Files.writeString(file, text, StandardCharsets.UTF_8);
    Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000L + second * 1000L));
  }

  @Test
  void readsTheFileAndAnswersFromIt(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    write(file, sample(), 0);
    try (FileEpcDirectory directory = FileEpcDirectory.of(file)) {
      assertEquals(Optional.of(LocalDate.of(2026, 3, 4)), directory.fileDate());
      assertTrue(directory.participant(Bic.parse("ALPHDEFFXXX")).isPresent());
      assertTrue(directory.participant(Bic.parse("ALPHDEFF100")).isPresent());
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100001"));
      assertEquals(4, directory.size());
    }
  }

  @Test
  void aBadFileAtStartStopsTheStart(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    write(file, "<schemeParticipants>", 0);
    assertThrows(EdsFormatException.class, () -> FileEpcDirectory.of(file));
    assertThrows(EdsFormatException.class, () -> FileEpcDirectory.of(dir.resolve("missing.xml")));
  }

  @Test
  void aChangedFileIsReadAndAnUnchangedOneIsNot(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    write(file, sample(), 0);
    try (FileEpcDirectory directory = FileEpcDirectory.of(file)) {
      assertFalse(directory.reloadIfChanged());

      write(file, sample().replace("PSDDE-BAFIN-100001", "PSDDE-BAFIN-100009"), 10);
      assertTrue(directory.reloadIfChanged());
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100009"));
      assertFalse(directory.hasAuthorisation("PSDDE-BAFIN-100001"));
      assertFalse(directory.reloadIfChanged());
    }
  }

  @Test
  void aBadNewFileKeepsTheLastGoodDirectory(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    write(file, sample(), 0);
    try (FileEpcDirectory directory = FileEpcDirectory.of(file)) {
      write(file, sample().replace("PSDDE-BAFIN-100001", "not-a-nan"), 10);
      assertThrows(EdsFormatException.class, directory::reloadIfChanged);
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100001"));
      assertTrue(directory.participant(Bic.parse("ALPHDEFFXXX")).isPresent());
    }
  }

  @Test
  void theChecksumIsCheckedOnEveryRead(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    Path sums = dir.resolve("sha256sum.txt");
    write(file, sample(), 0);
    Files.writeString(sums, digest(file) + "  " + file.getFileName() + "\n");
    try (FileEpcDirectory directory = new FileEpcDirectory(file, EdsFileLoader.Format.XML, sums)) {
      // A new file with an old checksum file is refused, and the old directory stays.
      write(file, sample().replace("PSDDE-BAFIN-100001", "PSDDE-BAFIN-100009"), 10);
      assertThrows(EdsFormatException.class, directory::reloadIfChanged);
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100001"));

      Files.writeString(sums, digest(file) + "  " + file.getFileName() + "\n");
      assertTrue(directory.reloadIfChanged());
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100009"));
    }
    write(file, sample(), 20);
    assertThrows(
        EdsFormatException.class, () -> new FileEpcDirectory(file, EdsFileLoader.Format.XML, sums));
  }

  @Test
  void theScheduledReloadPicksUpANewFile(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.xml");
    write(file, sample(), 0);
    try (FileEpcDirectory directory = FileEpcDirectory.of(file)) {
      directory.reloadEvery(Duration.ofMillis(50));
      assertThrows(IllegalStateException.class, () -> directory.reloadEvery(Duration.ofMillis(50)));
      write(file, sample().replace("PSDDE-BAFIN-100001", "PSDDE-BAFIN-100009"), 10);
      long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
      while (!directory.hasAuthorisation("PSDDE-BAFIN-100009") && System.nanoTime() < end) {
        Thread.sleep(20);
      }
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100009"));

      // A bad file in between does not stop the schedule.
      write(file, "<schemeParticipants>", 20);
      Thread.sleep(200);
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100009"));
      write(file, sample().replace("PSDDE-BAFIN-100001", "PSDDE-BAFIN-100010"), 30);
      end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
      while (!directory.hasAuthorisation("PSDDE-BAFIN-100010") && System.nanoTime() < end) {
        Thread.sleep(20);
      }
      assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100010"));
    }
  }

  private static String digest(Path file) throws Exception {
    return HexFormat.of()
        .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
  }
}
