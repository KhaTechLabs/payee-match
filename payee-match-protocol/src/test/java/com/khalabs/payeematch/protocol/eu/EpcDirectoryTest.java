package com.khalabs.payeematch.protocol.eu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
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
}
