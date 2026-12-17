package com.khatechlabs.payeematch.demo.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EdsEnvironment;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import com.khatechlabs.payeematch.protocol.eu.VopRole;
import com.khatechlabs.payeematch.protocol.eu.eds.EdsFormatException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * The EU directory of Demo Bank, from the inline settings (with the fields of the EDS) or from an
 * EDS file.
 *
 * @author Navjyot Joshi
 */
class EuDirectoryConfigurationTest {

  private static EuSchemeProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bind("demo.eu", EuSchemeProperties.class)
        .get();
  }

  @Test
  void theInlineDirectoryTakesAllTheFieldsOfTheEds() {
    EuSchemeProperties p =
        bind(
            Map.ofEntries(
                Map.entry("demo.eu.requester-bic", "SBRQDEF0XXX"),
                Map.entry("demo.eu.directory[0].bic", "RVMXDEF0XXX"),
                Map.entry("demo.eu.directory[0].authorisations[0]", "PSDDE-BAFIN-100001"),
                Map.entry("demo.eu.directory[0].roles[0]", "RESPON"),
                Map.entry("demo.eu.directory[0].readiness", "2025-02-01"),
                Map.entry("demo.eu.directory[0].leaving", "2030-12-31"),
                Map.entry("demo.eu.directory[0].account-holding-bics[0]", "BANKDEF0XXX"),
                Map.entry("demo.eu.directory[0].options.VERLEI.readiness", "2025-02-01"),
                Map.entry("demo.eu.directory[0].options.VERLEI.leaving", "2027-01-31"),
                Map.entry(
                    "demo.eu.directory[0].endpoints[0].uri", "https://vop.rvm.example/v1/payee"),
                Map.entry("demo.eu.directory[0].endpoints[0].priority", "1"),
                Map.entry(
                    "demo.eu.directory[0].endpoints[1].uri", "https://backup.rvm.example/v1/payee"),
                Map.entry("demo.eu.directory[0].endpoints[1].priority", "2"),
                Map.entry("demo.eu.directory[0].endpoints[1].valid-until", "2031-01-01T00:00:00Z"),
                Map.entry("demo.eu.directory[0].endpoints[2].uri", "https://test.rvm.example/v1/p"),
                Map.entry("demo.eu.directory[0].endpoints[2].environment", "TEST")));

    VopParticipant rvm = EuSchemeConfiguration.participant(p.directory().get(0));

    assertEquals(Set.of(VopRole.RESPON), rvm.roles());
    assertFalse(rvm.canRequest());
    assertEquals(LocalDate.of(2025, 2, 1), rvm.readiness().orElseThrow());
    assertEquals(LocalDate.of(2030, 12, 31), rvm.leaving().orElseThrow());
    assertEquals(Set.of(Bic.parse("BANKDEF0XXX")), rvm.accountHoldingBics());
    assertTrue(rvm.hasAuthorisation("psdde-bafin-100001"));
    assertTrue(rvm.options().get("VERLEI").isActiveOn(LocalDate.of(2026, 1, 1)));
    assertFalse(rvm.options().get("VERLEI").isActiveOn(LocalDate.of(2027, 2, 1)));

    Instant now = Instant.parse("2026-06-01T00:00:00Z");
    assertEquals(
        List.of(
            URI.create("https://vop.rvm.example/v1/payee"),
            URI.create("https://backup.rvm.example/v1/payee")),
        rvm.addresses(EdsEnvironment.LIVE, 1, now));
    assertEquals(
        List.of(URI.create("https://vop.rvm.example/v1/payee")),
        rvm.addresses(EdsEnvironment.LIVE, 1, Instant.parse("2032-01-01T00:00:00Z")));
    assertEquals(
        List.of(URI.create("https://test.rvm.example/v1/p")),
        rvm.addresses(EdsEnvironment.TEST, 1, now));
  }

  @Test
  void theShortFormStillMeansOneLiveAddress() {
    EuSchemeProperties p =
        bind(
            Map.of(
                "demo.eu.directory[0].bic", "SBOXDEF0XXX",
                "demo.eu.directory[0].endpoint", "https://sandbox.example/vop/v1/payee",
                "demo.eu.directory[0].identification-schemes[0]", "LEI"));
    VopParticipant sandbox = EuSchemeConfiguration.participant(p.directory().get(0));
    assertEquals(
        List.of(URI.create("https://sandbox.example/vop/v1/payee")),
        sandbox.addresses(EdsEnvironment.LIVE, 1, Instant.now()));
    assertTrue(sandbox.supportsScheme("LEI", LocalDate.of(2026, 6, 1)));
    assertTrue(sandbox.roles().isEmpty());
  }

  @Test
  void theDirectoryCanBeReadFromAnEdsFile(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("EDS-VOP-V1-F-2026-03-04.csv");
    Files.writeString(
        file,
        "participantBic,participantName,countryCode,nans,scheme,roles,readinessDate\n"
            + "ALPHDEFFXXX,Alpha Bank,DE,PSDDE-BAFIN-100001,VOP,REQUES,2025-02-01\n");
    EuSchemeProperties p =
        bind(Map.of("demo.eu.directory-file", file.toString(), "demo.eu.requester-bic", "X"));

    EpcDirectory directory = new EuSchemeConfiguration().epcDirectory(p);

    assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100001"));
    assertTrue(directory.participant(Bic.parse("ALPHDEFFXXX")).orElseThrow().canRequest());

    Files.writeString(file, "participantBic\nbad\n");
    assertThrows(EdsFormatException.class, () -> new EuSchemeConfiguration().epcDirectory(p));
  }
}
