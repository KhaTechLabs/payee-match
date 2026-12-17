package com.khatechlabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The in-memory copy of the EPC Directory Service.
 *
 * @author Navjyot Joshi
 */
class EpcDirectoryTest {

  private static final VopParticipant BANK =
      new VopParticipant(
          new Bic("COBADEFF"),
          Set.of("psdde-bafin-100005"),
          Optional.of(URI.create("https://vop.example.de")),
          Set.of("lei", "TXID"));

  @Test
  void findsParticipantsByEitherFormOfTheirBic() {
    StaticEpcDirectory directory = StaticEpcDirectory.of(List.of(BANK));
    assertEquals(Optional.of(BANK), directory.participant(new Bic("COBADEFFXXX")));
    assertEquals(Optional.of(BANK), directory.participant(new Bic("COBADEFF")));
    assertTrue(directory.participant(new Bic("COBADEFF500")).isEmpty());
    assertEquals(1, directory.size());
  }

  @Test
  void comparesAuthorisationsAndSchemesWithoutCase() {
    StaticEpcDirectory directory = StaticEpcDirectory.of(List.of(BANK));
    assertTrue(directory.hasAuthorisation("PSDDE-BAFIN-100005"));
    assertTrue(BANK.hasAuthorisation("PsdDE-BaFin-100005"));
    assertFalse(directory.hasAuthorisation("PSDDE-BAFIN-100006"));
    assertFalse(directory.hasAuthorisation(null));
    assertTrue(BANK.identificationSchemes().contains("LEI"));
    assertTrue(BANK.identificationSchemes().contains("txid"));
  }

  @Test
  void rejectsTwoEntriesForOneBic() {
    VopParticipant again =
        new VopParticipant(new Bic("COBADEFFXXX"), Set.of(), Optional.empty(), Set.of());
    assertThrows(IllegalArgumentException.class, () -> StaticEpcDirectory.of(List.of(BANK, again)));
  }

  private static VopParticipant rvm() {
    return new VopParticipant(
        new Bic("RVMAFRPPXXX"),
        Set.of("PSDFR-ACPR-1"),
        List.of(),
        Map.of(),
        Set.of(VopRole.RESPON),
        Set.of(new Bic("AAAAFRPPXXX"), new Bic("BBBBFRPP")),
        Optional.empty(),
        Optional.empty());
  }

  @Test
  void aParticipantIsFoundByTheBicsItAnswersFor() {
    StaticEpcDirectory directory = StaticEpcDirectory.of(List.of(BANK, rvm()));
    assertEquals("RVMAFRPPXXX", directory.participant(new Bic("AAAAFRPP")).get().bic().bic11());
    assertEquals("RVMAFRPPXXX", directory.participant(new Bic("BBBBFRPPXXX")).get().bic().bic11());
    assertEquals("RVMAFRPPXXX", directory.participant(new Bic("RVMAFRPP")).get().bic().bic11());
  }

  @Test
  void aParticipantsOwnBicWinsOverAnotherOneAnsweringForIt() {
    VopParticipant claims =
        new VopParticipant(
            new Bic("RVMAFRPPXXX"),
            Set.of(),
            List.of(),
            Map.of(),
            Set.of(),
            Set.of(new Bic("COBADEFFXXX")),
            Optional.empty(),
            Optional.empty());
    assertEquals(
        BANK, StaticEpcDirectory.of(List.of(BANK, claims)).participant(new Bic("COBADEFF")).get());
  }

  @Test
  void twoParticipantsAnsweringForOneBicAreRefused() {
    VopParticipant other =
        new VopParticipant(
            new Bic("RVMBFRPPXXX"),
            Set.of(),
            List.of(),
            Map.of(),
            Set.of(),
            Set.of(new Bic("AAAAFRPPXXX")),
            Optional.empty(),
            Optional.empty());
    assertThrows(
        IllegalArgumentException.class, () -> StaticEpcDirectory.of(List.of(rvm(), other)));
  }

  @Test
  void rolesAreReadAsBothWhenTheEntryNamesNone() {
    assertTrue(BANK.canRequest());
    assertTrue(BANK.canRespond());
    assertTrue(rvm().canRespond());
    assertFalse(rvm().canRequest());
  }

  @Test
  void optionsAndParticipantsAreInForceOnlyInsideTheirDates() {
    OptionPeriod period =
        new OptionPeriod(LocalDate.of(2026, 9, 20), Optional.of(LocalDate.of(2026, 12, 31)));
    assertFalse(period.isActiveOn(LocalDate.of(2026, 9, 19)));
    assertTrue(period.isActiveOn(LocalDate.of(2026, 9, 20)));
    assertTrue(period.isActiveOn(LocalDate.of(2026, 12, 31)));
    assertFalse(period.isActiveOn(LocalDate.of(2027, 1, 1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> new OptionPeriod(LocalDate.of(2026, 2, 1), Optional.of(LocalDate.of(2026, 1, 1))));

    VopParticipant p =
        new VopParticipant(
            new Bic("COBADEFFXXX"),
            Set.of(),
            List.of(),
            Map.of("verlei", period, "VCPROP", OptionPeriod.always()),
            Set.of(),
            Set.of(),
            Optional.of(LocalDate.of(2026, 9, 20)),
            Optional.empty());
    assertTrue(p.supportsScheme("LEI", LocalDate.of(2026, 10, 1)));
    assertFalse(p.supportsScheme("LEI", LocalDate.of(2027, 1, 1)));
    assertFalse(p.supportsScheme("BIC", LocalDate.of(2026, 10, 1)));
    assertTrue(p.supportsScheme("SOMETHING", LocalDate.of(2026, 10, 1)), "a proprietary code");
    assertFalse(p.isActiveOn(LocalDate.of(2026, 9, 19)));
    assertTrue(p.isActiveOn(LocalDate.of(2026, 9, 20)));
  }

  @Test
  void addressesAreChosenByEnvironmentVersionValidityAndPriority() {
    Instant now = Instant.parse("2026-10-01T00:00:00Z");
    URI primary = URI.create("https://a.example/vop");
    URI backup = URI.create("https://b.example/vop");
    VopParticipant p =
        new VopParticipant(
            new Bic("COBADEFFXXX"),
            Set.of(),
            List.of(
                new VopEndpoint(backup, EdsEnvironment.LIVE, 1, 2, Instant.MIN, Optional.empty()),
                new VopEndpoint(primary, EdsEnvironment.LIVE, 1, 1, Instant.MIN, Optional.empty()),
                new VopEndpoint(
                    URI.create("https://old.example"),
                    EdsEnvironment.LIVE,
                    1,
                    1,
                    Instant.MIN,
                    Optional.of(now.minusSeconds(1))),
                new VopEndpoint(
                    URI.create("https://v2.example"),
                    EdsEnvironment.LIVE,
                    2,
                    1,
                    Instant.MIN,
                    Optional.empty()),
                new VopEndpoint(
                    URI.create("https://test.example"),
                    EdsEnvironment.TEST,
                    1,
                    1,
                    Instant.MIN,
                    Optional.empty())),
            Map.of(),
            Set.of(),
            Set.of(),
            Optional.empty(),
            Optional.empty());
    assertEquals(List.of(primary, backup), p.addresses(EdsEnvironment.LIVE, 1, now));
    assertEquals(
        List.of(URI.create("https://test.example")), p.addresses(EdsEnvironment.TEST, 1, now));
  }
}
